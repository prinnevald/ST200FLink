package com.example.st200flink.protocol

import android.content.Context
import android.net.wifi.WifiManager
import com.example.st200flink.data.SamsungCameraDevice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.URI

class SamsungCameraClient(
    private val context: Context,
) {
    private val http = OkHttpClient()

    suspend fun discoverCamera(): SamsungCameraDevice =
        withContext(Dispatchers.IO) {
            discoverCameraBlocking()
        }

    private fun sendMSearch(
        socket: MulticastSocket,
        host: String,
        port: Int,
    ) {
        val targets = listOf(
            "urn:schemas-upnp-org:service:ContentDirectory:1",
            "urn:schemas-upnp-org:device:MediaServer:1",
            "ssdp:all",
        )

        for (target in targets) {
            val message =
                """
            M-SEARCH * HTTP/1.1
            HOST: $host:$port
            MAN: "ssdp:discover"
            MX: 2
            ST: $target
            
            """.trimIndent()
                    .replace("\n", "\r\n")
                    .toByteArray(Charsets.UTF_8)

            val packet = DatagramPacket(
                message,
                message.size,
                InetAddress.getByName(host),
                port,
            )

            socket.send(packet)
        }
    }

    private fun discoverCameraBlocking(): SamsungCameraDevice {
        val wifiManager = context.applicationContext
            .getSystemService(Context.WIFI_SERVICE) as WifiManager

        val multicastLock = wifiManager.createMulticastLock("samsung-camera-discovery")
        multicastLock.setReferenceCounted(false)

        val socket = MulticastSocket(null)
        val group = InetAddress.getByName("239.255.255.250")

        try {
            multicastLock.acquire()

            socket.reuseAddress = true
            socket.bind(InetSocketAddress(1901))
            socket.soTimeout = 5_000

            @Suppress("DEPRECATION")
            socket.joinGroup(group)

            // Actively ask the camera to announce itself.
            sendMSearch(socket, "239.255.255.250", 1901)
            sendMSearch(socket, "239.255.255.250", 1900)

            val buffer = ByteArray(8192)
            val packet = DatagramPacket(buffer, buffer.size)

            val deadline = System.currentTimeMillis() + 60_000

            while (System.currentTimeMillis() < deadline) {
                try {
                    socket.receive(packet)
                } catch (e: java.net.SocketTimeoutException) {
                    // Send another search every 5 seconds.
                    sendMSearch(socket, "239.255.255.250", 1901)
                    sendMSearch(socket, "239.255.255.250", 1900)
                    continue
                }

                val text = packet.data
                    .copyOf(packet.length)
                    .toString(Charsets.UTF_8)

                val location = parseLocationHeader(text)

                if (location != null) {
                    val uri = URI(location)

                    val controlUrl =
                        "${uri.scheme}://${uri.host}:${uri.port}/upnp/control/ContentDirectory1"

                    return SamsungCameraDevice(
                        locationUrl = location,
                        controlUrl = controlUrl,
                    )
                }
            }

            error(
                "Discovery timed out. Make sure the phone is connected to the camera Wi-Fi, " +
                        "mobile data is off, and the camera is in MobileLink/sharing mode."
            )
        } finally {
            try {
                @Suppress("DEPRECATION")
                socket.leaveGroup(group)
            } catch (_: Exception) {
            }

            socket.close()

            if (multicastLock.isHeld) {
                multicastLock.release()
            }
        }
    }

    suspend fun browseRaw(
        controlUrl: String,
        objectId: String,
    ): String =
        withContext(Dispatchers.IO) {
            val body = browseSoapBody(objectId)
                .toRequestBody("text/xml; charset=utf-8".toMediaType())

            val request = Request.Builder()
                .url(controlUrl)
                .post(body)
                .header(
                    "SOAPAction",
                    "\"urn:schemas-upnp-org:service:ContentDirectory:1#Browse\""
                )
                .header("User-Agent", "SamsungCameraAndroid/0.1 UPnP/1.0")
                .header("Connection", "close")
                .build()

            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    error("Browse failed: HTTP ${response.code}")
                }

                response.body?.string()
                    ?: error("Empty response body")
            }
        }

    suspend fun browse(
        controlUrl: String,
        objectId: String,
    ): List<com.example.st200flink.data.MediaEntry> {
        val raw = browseRaw(controlUrl, objectId)
        return UpnpParser.parseBrowseResponse(raw)
    }

    private fun parseLocationHeader(text: String): String? {
        return text
            .lineSequence()
            .firstOrNull { it.startsWith("LOCATION:", ignoreCase = true) }
            ?.substringAfter(":")
            ?.trim()
    }
}