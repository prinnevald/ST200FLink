package com.example.st200flink

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.st200flink.data.MediaEntry
import com.example.st200flink.data.SamsungCameraDevice
import com.example.st200flink.protocol.SamsungCameraClient
import com.example.st200flink.storage.MediaSaver
import kotlinx.coroutines.launch
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import androidx.compose.material3.CircularProgressIndicator

import android.net.ConnectivityManager
import com.example.st200flink.wifi.CameraWifiConnector

import kotlinx.coroutines.Job
import kotlinx.coroutines.delay

import androidx.compose.foundation.border
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.RadioButton
import androidx.compose.ui.window.Dialog

import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.PaddingValues

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            val darkColors = darkColorScheme(
                background = Color.Black,
                surface = Color.Black,
                primary = Color.White,
                onPrimary = Color.Black,
                onBackground = Color.White,
                onSurface = Color.White,
            )

            MaterialTheme(colorScheme = darkColors) {
                CameraGalleryScreen()
            }
        }
    }
}

@Composable
private fun CameraGalleryScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedSsidPrefix by remember {
        mutableStateOf("ST200")
    }

    val availableSsidPrefixes = listOf(
        "ST200",
        "Samsung",
        "WB",
        "NX",
        "DV",
        "EX2F"
    )

    val client = remember {
        SamsungCameraClient(context.applicationContext)
    }

    val wifiConnector = remember {
        CameraWifiConnector(context.applicationContext)
    }

    var wifiCallback by remember {
        mutableStateOf<ConnectivityManager.NetworkCallback?>(null)
    }

    var wifiWatcherJob by remember {
        mutableStateOf<Job?>(null)
    }

    val mediaSaver = remember {
        MediaSaver(context.applicationContext)
    }

    val imageLoader = remember {
        val dispatcher = Dispatcher().apply {
            maxRequests = 2
            maxRequestsPerHost = 1
        }

        val okHttpClient = OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .connectionPool(ConnectionPool(0, 1, TimeUnit.SECONDS))
            .retryOnConnectionFailure(true)
            .build()

        ImageLoader.Builder(context)
            .okHttpClient(okHttpClient)
            .crossfade(false)
            .build()
    }

    var menuOpen by remember { mutableStateOf(false) }
    var log by remember { mutableStateOf("Connect to camera Wi-Fi, then open menu → Discover camera.") }
    var device by remember { mutableStateOf<SamsungCameraDevice?>(null) }
    var entries by remember { mutableStateOf<List<MediaEntry>>(emptyList()) }
    var currentObjectId by remember { mutableStateOf("0") }

    val backStack = remember { mutableStateListOf<String>() }
    val selectedObjectIds = remember { mutableStateListOf<String>() }

    val downloadingObjectIds = remember { mutableStateListOf<String>() }
    val downloadedObjectIds = remember { mutableStateListOf<String>() }

    var showDownloadDialog by remember { mutableStateOf(false) }
    var downloadFinished by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableStateOf(0) }
    var downloadTotal by remember { mutableStateOf(0) }
    var downloadMessage by remember { mutableStateOf("") }
    var downloadSummary by remember { mutableStateOf("") }

    var showCameraTypeDialog by remember { mutableStateOf(false) }

    val requiredPermission =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.NEARBY_WIFI_DEVICES
        } else {
            Manifest.permission.ACCESS_FINE_LOCATION
        }

    val permissionLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { granted ->
            log = if (granted) {
                "Permission granted. Open menu → Discover camera."
            } else {
                "Permission denied. Discovery may fail."
            }
        }

    fun toggleSelection(entry: MediaEntry) {
        if (showDownloadDialog && !downloadFinished) return
        if (!entry.isDownloadable) return

        if (selectedObjectIds.contains(entry.objectId)) {
            selectedObjectIds.remove(entry.objectId)
        } else {
            selectedObjectIds.add(entry.objectId)
        }
    }

    fun discoverCamera() {
        val hasPermission =
            ContextCompat.checkSelfPermission(
                context,
                requiredPermission
            ) == PackageManager.PERMISSION_GRANTED

        if (!hasPermission) {
            permissionLauncher.launch(requiredPermission)
            return
        }

        scope.launch {
            try {
                log = "Listening on UDP 1901..."

                val foundDevice = client.discoverCamera()
                device = foundDevice
                currentObjectId = "0"
                backStack.clear()
                selectedObjectIds.clear()

                entries = client.browse(
                    controlUrl = foundDevice.controlUrl,
                    objectId = "0"
                )

                log = "Loaded ${entries.size} item(s). Open the folder."
            } catch (e: Exception) {
                log = "ERROR: ${e.message}"
            }
        }
    }

    fun connectWifiAndDiscover() {
        val hasPermission =
            ContextCompat.checkSelfPermission(
                context,
                requiredPermission
            ) == PackageManager.PERMISSION_GRANTED

        if (!hasPermission) {
            permissionLauncher.launch(requiredPermission)
            return
        }

        val prefixes = listOf(selectedSsidPrefix)

        // Important: if already connected, do NOT call requestNetwork again.
        // Just discover immediately.
        val currentSsid = wifiConnector.currentWifiSsid()

        if (
            currentSsid != null &&
            prefixes.any { currentSsid.startsWith(it, ignoreCase = true) }
        ) {
            log = "Already connected to $currentSsid. Discovering camera..."
            discoverCamera()
            return
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            log = "Connect manually to $selectedSsidPrefix Wi-Fi, then discover."
            discoverCamera()
            return
        }

        log = "Requesting connection to $selectedSsidPrefix Wi-Fi..."

        // Do not disconnect old callback unless we are sure it is stale.
        // Disconnecting an active WifiNetworkSpecifier callback can drop the camera Wi-Fi.
        wifiWatcherJob?.cancel()

        wifiCallback = wifiConnector.connectToCameraWifi(
            ssidPrefixes = prefixes,
            onAvailable = {
                scope.launch {
                    wifiWatcherJob?.cancel()
                    log = "Connected to $selectedSsidPrefix Wi-Fi. Discovering camera..."
                    discoverCamera()
                }
            },
            onUnavailable = {
                scope.launch {
                    wifiWatcherJob?.cancel()
                    log = "Could not connect to $selectedSsidPrefix Wi-Fi."
                }
            },
            onLost = {
                scope.launch {
                    log = "Camera Wi-Fi disconnected."
                }
            }
        )

        // Extra safety: while Android's Wi-Fi dialog/prompt is open, keep checking.
        // If Android connects automatically, we skip waiting for user selection.
        wifiWatcherJob = scope.launch {
            repeat(30) {
                delay(1000)

                val ssid = wifiConnector.currentWifiSsid()

                if (
                    ssid != null &&
                    prefixes.any { prefix -> ssid.startsWith(prefix, ignoreCase = true) }
                ) {
                    log = "Detected connection to $ssid. Discovering camera..."

                    wifiCallback?.let {
                        // This should also help close/cancel the still-open request.
                        wifiConnector.disconnect(it)
                        wifiCallback = null
                    }

                    discoverCamera()
                    return@launch
                }
            }

            log = "Still not connected to $selectedSsidPrefix Wi-Fi."
        }
    }

    fun openFolder(entry: MediaEntry) {
        val currentDevice = device ?: return

        scope.launch {
            try {
                backStack.add(currentObjectId)
                currentObjectId = entry.objectId
                selectedObjectIds.clear()

                entries = client.browse(
                    controlUrl = currentDevice.controlUrl,
                    objectId = entry.objectId
                )

                log = "Loaded ${entries.size} item(s)."
            } catch (e: Exception) {
                log = "ERROR: ${e.message}"
            }
        }
    }

    fun goBack() {
        val currentDevice = device ?: return
        if (backStack.isEmpty()) return

        val previousObjectId = backStack.removeAt(backStack.lastIndex)

        scope.launch {
            try {
                selectedObjectIds.clear()
                currentObjectId = previousObjectId

                entries = client.browse(
                    controlUrl = currentDevice.controlUrl,
                    objectId = previousObjectId
                )

                log = "Loaded ${entries.size} item(s)."
            } catch (e: Exception) {
                log = "ERROR: ${e.message}"
            }
        }
    }

    fun selectAllVisible() {
        selectedObjectIds.clear()

        entries
            .filter { it.isDownloadable }
            .forEach { selectedObjectIds.add(it.objectId) }

        log = "Selected ${selectedObjectIds.size} item(s)."
    }

    fun unselectAll() {
        selectedObjectIds.clear()
        log = "Selection cleared."
    }

    fun selectNewVisible() {
        selectedObjectIds.clear()

        entries
            .filter { it.isDownloadable && !downloadedObjectIds.contains(it.objectId) }
            .forEach { selectedObjectIds.add(it.objectId) }

        log = "Selected ${selectedObjectIds.size} not-yet-downloaded item(s) from this session."
    }

    fun downloadSelected() {
        val selectedEntries =
            entries.filter { selectedObjectIds.contains(it.objectId) && it.isDownloadable }

        if (selectedEntries.isEmpty()) {
            return
        }

        scope.launch {
            var downloaded = 0
            var skipped = 0
            var failed = 0

            downloadTotal = selectedEntries.size
            downloadProgress = 0
            downloadFinished = false
            downloadSummary = ""
            downloadMessage = "Preparing download..."
            showDownloadDialog = true

            for ((index, entry) in selectedEntries.withIndex()) {
                try {
                    downloadMessage = "Downloading ${entry.title}"
                    downloadProgress = index

                    if (!downloadingObjectIds.contains(entry.objectId)) {
                        downloadingObjectIds.add(entry.objectId)
                    }

                    mediaSaver.downloadToGallery(entry)
                    downloaded++

                    selectedObjectIds.remove(entry.objectId)

                    if (!downloadedObjectIds.contains(entry.objectId)) {
                        downloadedObjectIds.add(entry.objectId)
                    }
                } catch (e: Exception) {
                    failed++
                    downloadMessage = "Failed: ${entry.title}"
                } finally {
                    downloadingObjectIds.remove(entry.objectId)
                    downloadProgress = index + 1
                }
            }

            downloadFinished = true
            downloadSummary = "Downloaded: $downloaded, failed: $failed"
            downloadMessage = "Download complete"
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .padding(
                start = 10.dp,
                top = 64.dp,
                end = 10.dp,
                bottom = 10.dp
            )
    ) {
        Column(
            modifier = Modifier.fillMaxSize()
        ) {
            TopBar(
                selectedCount = selectedObjectIds.size,
                menuOpen = menuOpen,
                onMenuOpenChange = { menuOpen = it },
                onDiscover = {
                    menuOpen = false
                    connectWifiAndDiscover()
                },
                onBack = {
                    menuOpen = false
                    goBack()
                },
                onSelectAll = {
                    menuOpen = false
                    selectAllVisible()
                },
                onSelectNew = {
                    menuOpen = false
                    selectNewVisible()
                },
                onUnselectAll = {
                    menuOpen = false
                    unselectAll()
                },
                onDownloadSelected = {
                    menuOpen = false
                    downloadSelected()
                },
                onCameraTypeClick = {
                    showCameraTypeDialog = true
                },
                backEnabled = backStack.isNotEmpty(),
                downloadEnabled = selectedObjectIds.isNotEmpty(),
                availableSsidPrefixes = availableSsidPrefixes,
                selectedSsidPrefix = selectedSsidPrefix,
                onSsidPrefixSelected = { selectedSsidPrefix = it },
            )

            Spacer(modifier = Modifier.height(16.dp))

            if (entries.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = log,
                        color = Color.White.copy(alpha = 0.75f),
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(
                        bottom = if (selectedObjectIds.isNotEmpty()) 96.dp else 12.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ){
                    items(entries) { entry ->
                        GalleryItem(
                            entry = entry,
                            imageLoader = imageLoader,
                            selected = selectedObjectIds.contains(entry.objectId),
                            downloading = downloadingObjectIds.contains(entry.objectId),
                            downloaded = downloadedObjectIds.contains(entry.objectId),
                            onClick = {
                                if (showDownloadDialog && !downloadFinished) return@GalleryItem

                                if (entry.isContainer) {
                                    openFolder(entry)
                                } else {
                                    toggleSelection(entry)
                                }
                            }
                        )
                    }
                }
            }
        }
        if (selectedObjectIds.isNotEmpty() && !showDownloadDialog) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.92f))
                    .navigationBarsPadding()
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            ) {
                Button(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp),
                    onClick = { downloadSelected() }
                ) {
                    Text("Download ${selectedObjectIds.size} selected")
                }
            }
        }
        if (showDownloadDialog) {
            DownloadProgressDialog(
                message = downloadMessage,
                progress = downloadProgress,
                total = downloadTotal,
                finished = downloadFinished,
                summary = downloadSummary,
                onClose = {
                    showDownloadDialog = false
                    downloadFinished = false
                }
            )
        }

        if (showCameraTypeDialog) {
            CameraTypeDialog(
                prefixes = availableSsidPrefixes,
                selectedPrefix = selectedSsidPrefix,
                onSelect = {
                    selectedSsidPrefix = it
                    showCameraTypeDialog = false
                },
                onDismiss = {
                    showCameraTypeDialog = false
                }
            )
        }
    }
}

@Composable
private fun TopBar(
    selectedCount: Int,
    menuOpen: Boolean,
    onMenuOpenChange: (Boolean) -> Unit,
    onDiscover: () -> Unit,
    onBack: () -> Unit,
    onSelectAll: () -> Unit,
    onSelectNew: () -> Unit,
    onUnselectAll: () -> Unit,
    onDownloadSelected: () -> Unit,
    backEnabled: Boolean,
    downloadEnabled: Boolean,
    availableSsidPrefixes: List<String>,
    selectedSsidPrefix: String,
    onSsidPrefixSelected: (String) -> Unit,
    onCameraTypeClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "📷",
            color = Color.White,
            modifier = Modifier
                .clickable { onDiscover() }
                .padding(6.dp),
            style = MaterialTheme.typography.headlineMedium,
        )

        Spacer(modifier = Modifier.weight(1f))

        Box {
            Text(
                text = "☰",
                color = Color.White,
                modifier = Modifier
                    .clickable { onMenuOpenChange(true) }
                    .padding(6.dp),
                style = MaterialTheme.typography.headlineMedium,
            )

            DropdownMenu(
                expanded = menuOpen,
                onDismissRequest = { onMenuOpenChange(false) },
            ) {
                DropdownMenuItem(
                    text = { Text("Discover camera") },
                    onClick = onDiscover,
                )

                DropdownMenuItem(
                    text = { Text("Back") },
                    enabled = backEnabled,
                    onClick = onBack,
                )

                HorizontalDivider()

                DropdownMenuItem(
                    text = { Text("Select all") },
                    onClick = onSelectAll,
                )

                DropdownMenuItem(
                    text = { Text("Select new") },
                    onClick = onSelectNew,
                )

                DropdownMenuItem(
                    text = { Text("Unselect all") },
                    onClick = onUnselectAll,
                )

                HorizontalDivider()

                DropdownMenuItem(
                    text = { Text("Download selected") },
                    enabled = downloadEnabled,
                    onClick = onDownloadSelected,
                )

                HorizontalDivider()

                DropdownMenuItem(
                    text = { Text("Camera type: $selectedSsidPrefix") },
                    onClick = {
                        onMenuOpenChange(false)
                        onCameraTypeClick()
                    },
                )
            }
        }

        Spacer(modifier = Modifier.weight(1f))

        Text(
            text = if (selectedCount > 0) "$selectedCount selected" else "Select",
            color = Color.White,
            modifier = Modifier
                .clickable { onMenuOpenChange(true) }
                .padding(6.dp),
            style = MaterialTheme.typography.titleMedium,
        )
    }
}

@Composable
private fun GalleryItem(
    entry: MediaEntry,
    imageLoader: ImageLoader,
    selected: Boolean,
    downloading: Boolean,
    downloaded: Boolean,
    onClick: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.clickable { onClick() }
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .background(Color.DarkGray),
            contentAlignment = Alignment.Center,
        ) {
            if (entry.isContainer) {
                Text(
                    text = "📁",
                    color = Color.White,
                    style = MaterialTheme.typography.headlineLarge,
                )
            } else {
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current)
                        .data(entry.thumbnailUrl ?: entry.fullUrl)
                        .crossfade(false)
                        .build(),
                    imageLoader = imageLoader,
                    contentDescription = entry.title,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            }

            when {
                downloading -> {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(5.dp)
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.7f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = Color.White,
                        )
                    }
                }

                selected -> {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(5.dp)
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(Color.White),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "✓",
                            color = Color.Black,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }

                downloaded -> {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(5.dp)
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF3A3A3A)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "↓",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(5.dp))

        Text(
            text = displayDate(entry),
            color = Color.White,
            maxLines = 1,
            style = MaterialTheme.typography.bodySmall,
        )

        Text(
            text = displaySize(entry.size),
            color = Color.White.copy(alpha = 0.65f),
            maxLines = 1,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

private fun displaySize(size: Long?): String {
    if (size == null || size <= 0L) return "—"

    val mb = size / (1024.0 * 1024.0)

    return if (mb >= 1.0) {
        String.format("%.1f MB", mb)
    } else {
        String.format("%.0f KB", size / 1024.0)
    }
}

private fun displayDate(entry: MediaEntry): String {
    val raw = entry.date ?: return "—"
    val datePart = raw.substringBefore("T")

    val parts = datePart.split("-")

    if (parts.size == 3) {
        val year = parts[0].takeLast(2)
        val month = parts[1].toIntOrNull()?.toString() ?: parts[1]
        val day = parts[2].toIntOrNull()?.toString() ?: parts[2]

        return "$month/$day/$year"
    }

    return datePart
}

@Composable
private fun CameraTypeDialog(
    prefixes: List<String>,
    selectedPrefix: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF1A1A1A))
                .padding(16.dp)
        ) {
            Text(
                text = "Select camera type",
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
            )

            Spacer(modifier = Modifier.height(12.dp))

            prefixes.forEach { prefix ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelect(prefix) }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = prefix == selectedPrefix,
                        onClick = { onSelect(prefix) },
                    )

                    Spacer(modifier = Modifier.width(8.dp))

                    Text(
                        text = prefix,
                        color = Color.White,
                    )
                }
            }
        }
    }
}

@Composable
private fun DownloadProgressDialog(
    message: String,
    progress: Int,
    total: Int,
    finished: Boolean,
    summary: String,
    onClose: () -> Unit,
) {
    Dialog(
        onDismissRequest = {
            if (finished) onClose()
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFFC0C0C0))
                .border(2.dp, Color.White)
                .padding(2.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF000080))
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Text(
                    text = "Downloading photos",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                )
            }

            Column(
                modifier = Modifier.padding(16.dp)
            ) {
                Text(
                    text = message,
                    color = Color.Black,
                )

                Spacer(modifier = Modifier.height(12.dp))

                val fraction =
                    if (total > 0) progress.toFloat() / total.toFloat() else 0f

                LinearProgressIndicator(
                    progress = { fraction },
                    modifier = Modifier.fillMaxWidth(),
                    color = Color(0xFF000080),
                    trackColor = Color.White,
                )

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = "$progress / $total",
                    color = Color.Black,
                )

                if (finished) {
                    Spacer(modifier = Modifier.height(12.dp))

                    Text(
                        text = summary,
                        color = Color.Black,
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    Button(
                        onClick = onClose,
                        modifier = Modifier.align(Alignment.End)
                    ) {
                        Text("OK")
                    }
                }
            }
        }
    }
}