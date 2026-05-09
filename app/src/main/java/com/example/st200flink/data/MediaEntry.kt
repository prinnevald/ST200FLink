package com.example.st200flink.data

data class MediaEntry(
    val objectId: String,
    val parentId: String,
    val title: String,
    val isContainer: Boolean,
    val fullUrl: String?,
    val thumbnailUrl: String?,
    val size: Long?,
    val protocolInfo: String?,
    val date: String? = null,
) {
    val isDownloadable: Boolean
        get() = !isContainer && fullUrl != null
}