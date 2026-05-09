package com.example.st200flink.protocol

import com.example.st200flink.data.MediaEntry
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory

private data class Resource(
    val url: String,
    val size: Long?,
    val protocolInfo: String?,
)

object UpnpParser {
    fun parseBrowseResponse(soapXml: String): List<MediaEntry> {
        val didlXml = extractResultXml(soapXml)

        if (didlXml.isBlank()) {
            return emptyList()
        }

        val doc = parseXml(didlXml)
        val root = doc.documentElement
        val entries = mutableListOf<MediaEntry>()

        val children = root.childNodes

        for (i in 0 until children.length) {
            val node = children.item(i)

            if (node.nodeType != Node.ELEMENT_NODE) {
                continue
            }

            val element = node as Element
            val localName = element.localName ?: element.nodeName.substringAfter(":")

            if (localName != "container" && localName != "item") {
                continue
            }

            val isContainer = localName == "container"
            val title = findFirstText(element, "title") ?: "Untitled"

            val date = findFirstText(element, "date")

            val resources = findAllElements(element, "res").mapNotNull { resElement ->
                val url = resElement.textContent?.trim().orEmpty()

                if (url.isBlank()) {
                    null
                } else {
                    Resource(
                        url = url,
                        size = resElement.getAttribute("size").toLongOrNull(),
                        protocolInfo = resElement.getAttribute("protocolInfo"),
                    )
                }
            }

            val full = chooseBestResource(resources)
            val thumbnail = chooseThumbnailResource(resources)

            entries.add(
                MediaEntry(
                    objectId = element.getAttribute("id"),
                    parentId = element.getAttribute("parentID"),
                    title = title,
                    date = date,
                    isContainer = isContainer,
                    fullUrl = full?.url,
                    thumbnailUrl = thumbnail?.url,
                    size = full?.size,
                    protocolInfo = full?.protocolInfo,
                )
            )
        }

        return entries
    }

    private fun extractResultXml(soapXml: String): String {
        val doc = parseXml(soapXml)
        val result = findFirstElement(doc.documentElement, "Result")
        return result?.textContent?.trim().orEmpty()
    }

    private fun parseXml(xml: String) =
        DocumentBuilderFactory.newInstance()
            .apply {
                isNamespaceAware = true
            }
            .newDocumentBuilder()
            .parse(InputSource(StringReader(xml)))

    private fun findFirstText(parent: Element, localName: String): String? {
        return findFirstElement(parent, localName)
            ?.textContent
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    }

    private fun findFirstElement(parent: Element, localName: String): Element? {
        val children = parent.childNodes

        for (i in 0 until children.length) {
            val node = children.item(i)

            if (node.nodeType == Node.ELEMENT_NODE) {
                val element = node as Element
                val currentLocalName = element.localName ?: element.nodeName.substringAfter(":")

                if (currentLocalName == localName) {
                    return element
                }

                val nested = findFirstElement(element, localName)

                if (nested != null) {
                    return nested
                }
            }
        }

        return null
    }

    private fun findAllElements(parent: Element, localName: String): List<Element> {
        val result = mutableListOf<Element>()
        val children = parent.childNodes

        for (i in 0 until children.length) {
            val node = children.item(i)

            if (node.nodeType == Node.ELEMENT_NODE) {
                val element = node as Element
                val currentLocalName = element.localName ?: element.nodeName.substringAfter(":")

                if (currentLocalName == localName) {
                    result.add(element)
                }

                result.addAll(findAllElements(element, localName))
            }
        }

        return result
    }

    private fun chooseBestResource(resources: List<Resource>): Resource? {
        return resources.maxByOrNull { resource ->
            val text = "${resource.url} ${resource.protocolInfo}".lowercase()
            var score = 0.0

            if (
                text.contains("jpeg_tn") ||
                text.contains("jpg_tn") ||
                text.contains("_tn") ||
                text.contains("thumbnail") ||
                text.contains("thumb")
            ) {
                score -= 10_000.0
            }

            if (
                text.contains("jpeg_lrg") ||
                text.contains("jpg_lrg") ||
                text.contains("jpeg_org") ||
                text.contains("image/jpeg") ||
                text.contains(".jpg") ||
                text.contains(".jpeg") ||
                text.contains(".mp4") ||
                text.contains("video/")
            ) {
                score += 1_000.0
            }

            score += (resource.size ?: 0L).coerceAtMost(10_000_000L) / 1024.0

            score
        }
    }

    private fun chooseThumbnailResource(resources: List<Resource>): Resource? {
        return resources.maxByOrNull { resource ->
            val text = "${resource.url} ${resource.protocolInfo}".lowercase()
            var score = 0.0

            if (
                text.contains("jpeg_tn") ||
                text.contains("jpg_tn") ||
                text.contains("_tn") ||
                text.contains("thumbnail") ||
                text.contains("thumb")
            ) {
                score += 10_000.0
            }

            if (
                text.contains("jpeg_lrg") ||
                text.contains("jpg_lrg") ||
                text.contains("large") ||
                text.contains(".mp4") ||
                text.contains("video/")
            ) {
                score -= 5_000.0
            }

            score -= (resource.size ?: 0L) / 1024.0

            score
        }
    }
}