package org.famlogic.feature.feed

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.famlogic.core.api.models.FeedPhoto
import org.famlogic.core.chat.PickedFile
import org.famlogic.core.feed.FeedBackend
import org.famlogic.core.feed.FeedModel
import org.famlogic.core.feed.FeedPictures
import org.famlogic.core.ui.FamTheme
import org.famlogic.core.ui.UiPrefs
import org.famlogic.feature.chat.ChatDevice
import org.famlogic.feature.chat.LocalChatDevice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private fun png(color: Int): ByteArray {
    val bmp = android.graphics.Bitmap.createBitmap(120, 80, android.graphics.Bitmap.Config.ARGB_8888)
    bmp.eraseColor(color)
    return ByteArrayOutputStream().also { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
}

private class PicturesFeed : FeedBackend by org.famlogic.core.feed.NoFeedBackend {
    val posted = mutableListOf<String>()
    var withPictures = org.famlogic.core.api.models.FeedPost(
        "p1", 1, "m-g1", "Lake day", false, OffsetDateTime.parse("2026-12-22T10:00:00Z"), true, 0, emptyList(),
        photos = listOf(FeedPhoto("f1", "lake.png", FeedPhoto.ContentType.imageSlashPng, 100), FeedPhoto("f2", "dock.png", FeedPhoto.ContentType.imageSlashPng, 100)),
    )
    override suspend fun posts(groupId: String, before: OffsetDateTime?, limit: Int) = org.famlogic.core.feed.FeedPage(listOf(withPictures), true, true)
    override suspend fun names(groupId: String) = mapOf("m-g1" to "Mira Cedar")
    override suspend fun photo(groupId: String, postId: String, fileId: String): ByteArray? = if (fileId == "f1") png(0xFF2E7D32.toInt()) else null
    override suspend fun post(groupId: String, text: String, pinned: Boolean, changeId: String, pictures: List<PickedFile>, publishAt: OffsetDateTime?) { posted += "$text ${pictures.map { it.name }}" + (publishAt?.let { " at $it" } ?: "") }
}

private class PickDevice(val files: List<PickedFile>) : ChatDevice {
    override fun pickFiles(done: (List<PickedFile>) -> Unit) = done(files)
    override fun canRecord() = false
    override fun startRecording(onTick: (Int) -> Unit, onDone: (PickedFile?, String) -> Unit) {}
    override fun stopRecording() {}
    override fun play(bytes: ByteArray, contentType: String, onEnd: () -> Unit) {}
    override fun stopPlaying() {}
    override fun view(name: String, contentType: String, bytes: ByteArray) {}
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h2400dp-xxhdpi")
class FeedPicturesTest {
    @get:Rule val rule = createComposeRule()
    private val today = LocalDate.of(2026, 12, 22)
    private fun model(b: FeedBackend) = FeedModel({ b }, CoroutineScope(Dispatchers.Unconfined)).also { it.open("g1") }

    @Test fun picturesShowWithWebsNamesAndOneThatFailsSaysSo() {
        val m = model(PicturesFeed())
        rule.setContent { FamTheme(UiPrefs()) { FeedScreen(m, {}, ZoneOffset.UTC, { today }) } }
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Pictures on the post by Mira Cedar").assertExists()
        rule.onNodeWithContentDescription("Picture 1 of 2 on the post by Mira Cedar: lake.png").assertExists()
        rule.onNodeWithText("Could not open picture 2.").assertExists()
        rule.onRoot().captureRoboImage(System.getenv("FAMLOGIC_SHOTS")?.let { "$it/feed-pictures-phone.png" } ?: "build/outputs/feed-pictures-phone.png")
    }

    @Test fun aPostCanBeOnlyPicturesAndTheyGoWithIt() {
        val b = PicturesFeed()
        val m = model(b)
        val pic = PickedFile("lake.png", "image/png", png(0xFF1565C0.toInt()))
        rule.setContent { FamTheme(UiPrefs()) { androidx.compose.runtime.CompositionLocalProvider(LocalChatDevice provides PickDevice(listOf(pic))) { FeedScreen(m, {}, ZoneOffset.UTC, { today }) } } }
        rule.onNodeWithText(FeedPictures.EXPLAINER).assertExists()
        rule.onNodeWithText("Add pictures").performClick()
        rule.onNodeWithText(FeedPictures.chosen(1)).assertExists()
        rule.onNodeWithContentDescription("Remove picture lake.png").assertExists()
        rule.onNodeWithText("Post").performClick()
        assertEquals(listOf(" [lake.png]"), b.posted)
        assertTrue(m.state.value.pictures.isEmpty())
    }

    @Test fun onlyFivePicturesAndOnlyPictures() {
        val m = model(PicturesFeed())
        val many = (1..7).map { PickedFile("p$it.jpg", "image/jpeg", ByteArray(3)) }
        m.addPictures(many + PickedFile("a.pdf", "application/pdf", ByteArray(3)))
        assertEquals(5, m.state.value.pictures.size)
        assertEquals(FeedPictures.ONLY_PICTURES, m.state.value.error)
        m.removePicture(0)
        assertEquals(listOf("p2.jpg", "p3.jpg", "p4.jpg", "p5.jpg"), m.state.value.pictures.map { it.name })
    }

    @Test fun aPostCanBeSetToAppearLaterAndAScheduledOneSaysSoAndOffersNoReplies() {
        val b = PicturesFeed()
        b.withPictures = b.withPictures.copy(photos = null, scheduled = true, posted = OffsetDateTime.parse("2026-12-24T09:00:00Z"))
        val m = model(b)
        rule.setContent { FamTheme(UiPrefs()) { FeedScreen(m, {}, ZoneOffset.UTC, { today }) } }
        rule.onNodeWithText("Mira Cedar  Scheduled for Thu 24 Dec, 9:00 AM. Only you can see it until then").assertExists()
        rule.onNodeWithContentDescription("Comment").assertDoesNotExist()
        assertEquals(java.time.OffsetDateTime.parse("2026-12-24T09:00:00Z"), org.famlogic.core.feed.FeedWords.publishAt("2026-12-24 09:00", ZoneOffset.UTC))
        assertEquals(null, org.famlogic.core.feed.FeedWords.publishAt("", ZoneOffset.UTC))
        m.type("Happy new year"); m.later("2026-12-31 23:59"); m.post()
        assertEquals(1, b.posted.size)
        assertTrue(b.posted.single().startsWith("Happy new year [] at 2026-12-31T23:59"))
        assertEquals("", m.state.value.later)
    }
}
