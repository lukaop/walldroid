package com.lukaop.walldroid.editor

import android.content.Intent

sealed interface ExternalEntry {
    data class LoadImage(
        val uriString: String,
        val fromAttachData: Boolean,
    ) : ExternalEntry

    data object OpenEmpty : ExternalEntry
}

object IntentParser {

    fun parse(
        action: String?,
        type: String?,
        dataUri: String?,
        streamUri: String?,
    ): ExternalEntry = when (action) {
        Intent.ACTION_SEND -> {
            val validStream = streamUri?.takeIf { it.isNotBlank() }
            if (isImageMimeType(type) && validStream != null) {
                ExternalEntry.LoadImage(uriString = validStream, fromAttachData = false)
            } else {
                ExternalEntry.OpenEmpty
            }
        }

        Intent.ACTION_ATTACH_DATA -> {
            val validData = dataUri?.takeIf { it.isNotBlank() }
            val allowedType = type == null || isImageMimeType(type)
            if (allowedType && validData != null) {
                ExternalEntry.LoadImage(uriString = validData, fromAttachData = true)
            } else {
                ExternalEntry.OpenEmpty
            }
        }

        else -> ExternalEntry.OpenEmpty
    }

    private fun isImageMimeType(type: String?): Boolean =
        type?.startsWith(IMAGE_MIME_PREFIX, ignoreCase = true) == true

    private const val IMAGE_MIME_PREFIX = "image/"
}
