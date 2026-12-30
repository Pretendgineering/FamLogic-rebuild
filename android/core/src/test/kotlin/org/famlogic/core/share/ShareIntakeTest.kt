package org.famlogic.core.share

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShareIntakeTest {
    private val send = "android.intent.action.SEND"

    @Test fun plainTextIsTaken() {
        assertEquals("Dentist Friday at 3pm", ShareIntake.text(send, "text/plain", "  Dentist Friday\n at 3pm ", null))
    }

    @Test fun aPageSharedFromABrowserKeepsItsTitleAndAddress() {
        assertEquals("Lentil soup https://example.org/soup", ShareIntake.text(send, "text/plain", "https://example.org/soup", "Lentil soup"))
    }

    @Test fun subjectIsNotMixedIntoOrdinaryWords() {
        assertEquals("Pick up the parcel", ShareIntake.text(send, "text/plain", "Pick up the parcel", "Note"))
    }

    @Test fun otherSharesAreNotTaken() {
        assertNull(ShareIntake.text(send, "image/png", "words", null))
        assertNull(ShareIntake.text("android.intent.action.VIEW", "text/plain", "words", null))
        assertNull(ShareIntake.text(send, "text/plain", "   ", null))
        assertNull(ShareIntake.text(send, null, "words", null))
    }

    @Test fun controlCharactersAreDroppedAndLengthIsCapped() {
        assertEquals("ab", ShareIntake.text(send, "text/plain; charset=utf-8", "a\u0000\u0007b", null))
        assertEquals(ShareIntake.MAX, ShareIntake.text(send, "text/plain", "x".repeat(1000), null)!!.length)
    }
}
