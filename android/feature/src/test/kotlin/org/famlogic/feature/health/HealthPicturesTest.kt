package org.famlogic.feature.health

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.famlogic.core.api.models.HealthEntry
import org.famlogic.core.health.HealthBackend
import org.famlogic.core.health.HealthModel
import org.famlogic.core.ui.Fam
import org.famlogic.core.ui.FamTheme
import org.famlogic.core.ui.SchemePref
import org.famlogic.core.ui.UiPrefs
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Pictures of every Health tab, with made-up people only. Set FAMLOGIC_SHOTS to keep them. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h2400dp-xxhdpi")
class HealthPicturesTest {
    @get:Rule val rule = createComposeRule()
    private val dir = File(System.getenv("FAMLOGIC_SHOTS") ?: "build/screenshots").apply { mkdirs() }

    private fun shoot(b: HealthBackend, tab: String?, name: String, dark: Boolean = false, more: () -> Unit = {}) {
        val m = HealthModel({ b }, CoroutineScope(Dispatchers.Unconfined), clock = { Instant.parse("2026-12-24T09:00:00Z") }, zone = ZoneOffset.UTC)
        m.open("g1", "me")
        val prefs = UiPrefs(scheme = if (dark) SchemePref.Dark else SchemePref.Light)
        rule.setContent { FamTheme(prefs) { Column(Modifier.background(Fam.colors.bg).padding(16.dp)) { HealthCard(m) } } }
        rule.waitForIdle()
        if (tab != null) { rule.onNodeWithText(tab).performScrollTo().performClick(); rule.waitForIdle() }
        more()
        rule.onRoot().captureRoboImage(File(dir, "health-$name-${if (dark) "dark" else "phone"}.png").path)
    }

    private fun log() = FakeHealth().also { f ->
        f.entries = f.entries + listOf(
            entry("e4", HealthEntry.Kind.measure, "72.0", "kg", "weight", at = "2026-12-20T08:00:00Z"),
            entry("e5", HealthEntry.Kind.measure, "71.4", "kg", "weight", at = "2026-12-15T08:00:00Z"),
            entry("e6", HealthEntry.Kind.water, "500", "ml", at = "2026-12-23T08:00:00Z"),
            entry("e7", HealthEntry.Kind.water, "750", "ml", at = "2026-12-24T08:00:00Z"),
        )
    }

    @Test fun logLight() = shoot(log(), null, "log")
    @Test fun logDark() = shoot(log(), null, "log", dark = true)
    @Test fun trendsLight() = shoot(log(), "Trends", "trends")
    @Test fun trendsDark() = shoot(log(), "Trends", "trends", dark = true)
    @Test fun medicinesLight() = shoot(FakeMeds(), "Medicines", "medicines")
    @Test fun medicinesDark() = shoot(FakeMeds(), "Medicines", "medicines", dark = true)
    @Test fun conditionsLight() = shoot(FakeMeds(), "Conditions", "conditions")
    @Test fun visitsLight() = shoot(FakeNotes(), "Visit notes", "visits")
    @Test fun illnessLight() = shoot(FakeNotes(), "Illness", "illness")
    @Test fun careLight() = shoot(FakeCare(), "Who can read", "care")
    @Test fun careDark() = shoot(FakeCare(), "Who can read", "care", dark = true)
    @Test fun carerView() = shoot(FakeCare(), "Who can read", "carer-view") { rule.onNodeWithContentDescription("Read Casey Cedar's records").performClick(); rule.waitForIdle() }
}
