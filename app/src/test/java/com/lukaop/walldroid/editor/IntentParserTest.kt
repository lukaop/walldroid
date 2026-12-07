package com.lukaop.walldroid.editor

import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Test

class IntentParserTest {

    @Test
    fun actionSendWithImageTypeAndStreamUriLoadsImageWithoutAttachFlag() {
        val result = IntentParser.parse(
            action = Intent.ACTION_SEND,
            type = "image/jpeg",
            dataUri = null,
            streamUri = "content://media/external/images/media/42",
        )

        assertEquals(
            ExternalEntry.LoadImage(
                uriString = "content://media/external/images/media/42",
                fromAttachData = false,
            ),
            result,
        )
    }

    @Test
    fun actionAttachDataWithImageTypeAndDataUriLoadsImageWithAttachFlag() {
        val result = IntentParser.parse(
            action = Intent.ACTION_ATTACH_DATA,
            type = "image/png",
            dataUri = "content://com.android.providers.media.documents/document/image%3A99",
            streamUri = null,
        )

        assertEquals(
            ExternalEntry.LoadImage(
                uriString = "content://com.android.providers.media.documents/document/image%3A99",
                fromAttachData = true,
            ),
            result,
        )
    }

    @Test
    fun actionAttachDataWithNullTypeStillAcceptsValidDataUri() {
        val result = IntentParser.parse(
            action = Intent.ACTION_ATTACH_DATA,
            type = null,
            dataUri = "content://photos/100",
            streamUri = null,
        )

        assertEquals(
            ExternalEntry.LoadImage(
                uriString = "content://photos/100",
                fromAttachData = true,
            ),
            result,
        )
    }

    @Test
    fun unsupportedActionsNonImageTypesAndMissingUrisReturnOpenEmpty() {
        assertEquals(
            ExternalEntry.OpenEmpty,
            IntentParser.parse(
                action = Intent.ACTION_SET_WALLPAPER,
                type = "image/jpeg",
                dataUri = "content://photos/1",
                streamUri = "content://photos/1",
            ),
        )
        assertEquals(
            ExternalEntry.OpenEmpty,
            IntentParser.parse(
                action = Intent.ACTION_MAIN,
                type = null,
                dataUri = null,
                streamUri = null,
            ),
        )
        assertEquals(
            ExternalEntry.OpenEmpty,
            IntentParser.parse(
                action = Intent.ACTION_SEND,
                type = "text/plain",
                dataUri = null,
                streamUri = "content://notes/1",
            ),
        )
        assertEquals(
            ExternalEntry.OpenEmpty,
            IntentParser.parse(
                action = Intent.ACTION_SEND,
                type = null,
                dataUri = null,
                streamUri = "content://photos/1",
            ),
        )
        assertEquals(
            ExternalEntry.OpenEmpty,
            IntentParser.parse(
                action = Intent.ACTION_SEND,
                type = "image/jpeg",
                dataUri = "content://photos/1",
                streamUri = null,
            ),
        )
        assertEquals(
            ExternalEntry.OpenEmpty,
            IntentParser.parse(
                action = Intent.ACTION_SEND,
                type = "image/jpeg",
                dataUri = null,
                streamUri = "   ",
            ),
        )
        assertEquals(
            ExternalEntry.OpenEmpty,
            IntentParser.parse(
                action = Intent.ACTION_ATTACH_DATA,
                type = "video/mp4",
                dataUri = "content://videos/1",
                streamUri = null,
            ),
        )
        assertEquals(
            ExternalEntry.OpenEmpty,
            IntentParser.parse(
                action = Intent.ACTION_ATTACH_DATA,
                type = "image/png",
                dataUri = null,
                streamUri = "content://photos/1",
            ),
        )
        assertEquals(
            ExternalEntry.OpenEmpty,
            IntentParser.parse(
                action = null,
                type = "image/png",
                dataUri = "content://photos/1",
                streamUri = "content://photos/1",
            ),
        )
    }
}
