package org.famlogic.feature.ledger

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import com.github.takahirom.roborazzi.captureRoboImage
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.famlogic.core.api.models.LedgerForecast
import org.famlogic.core.api.models.LedgerForecastAccount
import org.famlogic.core.api.models.LedgerForecastCurrency
import org.famlogic.core.api.models.LedgerForecastItem
import org.famlogic.core.api.models.LedgerForecastWindow
import org.famlogic.core.api.models.LedgerPay
import org.famlogic.core.api.models.LedgerPayRequest
import org.famlogic.core.ledger.BudgetSuite
import org.famlogic.core.ledger.ForecastBackend
import org.famlogic.core.ledger.NoForecastBackend
import org.famlogic.core.session.ShellProblem
import org.famlogic.core.ui.FamTheme
import org.famlogic.core.ui.SchemePref
import org.famlogic.core.ui.UiMode
import org.famlogic.core.ui.UiPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

class FakeForecast(val refuse: Boolean = false, val empty: Boolean = false) : ForecastBackend by NoForecastBackend {
    val log = mutableListOf<String>()
    val pay = mutableListOf(LedgerPay(id = "y1", name = "Jules pay", currency = "USD", amount = 250000, start = "2026-12-31", rule = "FREQ=MONTHLY"))
    override suspend fun forecast(groupId: String, days: Int, period: String): LedgerForecast {
        if (refuse) throw ShellProblem("Budget is off for this group, or you do not have a ledger here.")
        log += "forecast $days $period"
        return LedgerForecast(
            from = "2026-12-24", to = "2027-02-22", period = LedgerForecast.Period.month,
            items = if (empty) emptyList() else listOf(
                LedgerForecastItem(date = "2026-12-28", kind = LedgerForecastItem.Kind.bill, name = "Rent", currency = "USD", amount = 120000, estimated = false, overdue = false),
                LedgerForecastItem(date = "2026-12-24", kind = LedgerForecastItem.Kind.bill, name = "Water", currency = "USD", amount = 6000, estimated = true, overdue = true),
                LedgerForecastItem(date = "2027-01-05", kind = LedgerForecastItem.Kind.subscription, name = "Lake Music", currency = "USD", amount = 999, estimated = false, overdue = false),
            ),
            currencies = listOf(LedgerForecastCurrency(currency = "USD", obligations = 126999, estimated = 6000, known = true, available = 100000, left = -26999, short = true, income = 0)),
            accounts = listOf(LedgerForecastAccount(id = "a1", name = "Cedar checking", currency = "USD", balance = 100000, lowest = -26999, lowestOn = "2026-12-28", ending = -26999, short = true)),
            periods = listOf(LedgerForecastWindow(currency = "USD", start = "2026-12-24", end = "2027-01-23", obligations = 126999, count = 3)),
        )
    }
    override suspend fun pays(groupId: String) = pay.toList()
    override suspend fun savePay(groupId: String, id: String?, request: LedgerPayRequest) { log += "pay ${id ?: "new"} ${request.name} ${request.currency} ${request.amount} ${request.start} ${request.rule} ${request.accountId}" }
    override suspend fun deletePay(groupId: String, id: String) { log += "remove $id" }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h2400dp-xxhdpi")
class ForecastTest {
    @get:Rule val rule = createComposeRule()
    private val out = File(System.getenv("FAMLOGIC_SHOTS") ?: "build/screenshots")
    private fun shot(name: String) { out.mkdirs(); rule.onRoot().captureRoboImage(File(out, "ledger-$name.png").path) }
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private fun suite(f: FakeForecast = FakeForecast(), family: FakeForecast = FakeForecast(refuse = true)) =
        BudgetSuite.over(scope, ledger = FakeLedger(), forecast = f, familyForecast = family, today = { LocalDate.of(2026, 12, 24) }).also { it.open("g1") }

    @Test fun theForecastSetsWhatFallsDueAgainstWhatIsHeldAndSaysWhenShort() {
        val s = suite()
        rule.setContent { FamTheme(UiPrefs()) { LedgerCard(s) } }
        rule.onNodeWithText("Forecast").performScrollTo().performClick()
        rule.onNodeWithText("1,269.99 USD due").assertExists()
        rule.onNodeWithText("60.00 USD of that is an estimate.").assertExists()
        rule.onNodeWithText("1,000.00 USD on hand in cash accounts, 269.99 USD short after.").assertExists()
        rule.onNodeWithText("Cedar checking, Goes below zero").assertExists()
        rule.onNodeWithText("Water, 60.00 USD (estimate)").assertExists()
        rule.onNodeWithText("Past due, counted as today, bill").assertExists()
        shot("forecast-phone")
    }

    @Test fun lookingFurtherAheadAsksAgain() {
        val f = FakeForecast()
        val s = suite(f)
        rule.setContent { FamTheme(UiPrefs()) { LedgerCard(s) } }
        rule.onNodeWithText("Forecast").performScrollTo().performClick()
        rule.onNodeWithText("90 days").performClick()
        rule.onNodeWithText("Each week").performClick()
        assertEquals("forecast 90 month", f.log.last { it.endsWith("month") })
        assertEquals("forecast 90 week", f.log.last())
    }

    @Test fun payYouExpectIsPrivateExactAndNeverInTheFamilysForecast() {
        val f = FakeForecast()
        val s = suite(f)
        rule.setContent { FamTheme(UiPrefs()) { LedgerCard(s) } }
        rule.onNodeWithText("Forecast").performScrollTo().performClick()
        rule.onNodeWithText("Jules pay, 2,500.00 USD").assertExists()
        rule.onNodeWithText("Add pay you expect").performClick()
        rule.onNodeWithContentDescription("Name").performTextReplacement("Cedar pay")
        rule.onNodeWithContentDescription("Amount in USD").performTextReplacement("1800.5")
        shot("add-pay-phone")
        rule.onNodeWithText("Save").performClick()
        assertEquals("pay new Cedar pay USD 180050 2026-12-24 FREQ=MONTHLY null", f.log.last { it.startsWith("pay") })
        rule.onNodeWithText("Remove Jules pay").performClick()
        assertEquals("remove y1", f.log.last { it.startsWith("remove") })
        rule.onNodeWithText("The family's").performClick()
        rule.onNodeWithText("Your pay").assertDoesNotExist()
    }

    @Test fun anAmountWithTooManyDecimalsSavesNothing() {
        val f = FakeForecast()
        val s = suite(f)
        s.forecast.startPay("USD")
        s.forecast.edit(s.forecast.state.value.form!!.copy(name = "Odd", amount = "10.123"))
        s.forecast.savePay()
        assertTrue(s.forecast.state.value.error.startsWith("Enter the amount as a number above zero"))
        assertTrue(f.log.none { it.startsWith("pay") })
    }

    @Test fun nothingDueAndARefusedFamilyForecastSayPlainly() {
        val s = suite(FakeForecast(empty = true))
        rule.setContent { FamTheme(UiPrefs()) { LedgerCard(s) } }
        rule.onNodeWithText("Forecast").performScrollTo().performClick()
        rule.onNodeWithText("Nothing is due in this time. Add bills or subscriptions to see what is coming.").assertExists()
        rule.onNodeWithText("The family's").performClick()
        rule.onNodeWithText("The family's forecast is not available to you. A Group Admin can change who sees it.").assertExists()
    }

    @Test fun pictureInEasyAndDark() {
        val s = suite()
        rule.setContent { FamTheme(UiPrefs(mode = UiMode.Easy, scheme = SchemePref.Dark)) { LedgerCard(s) } }
        rule.onNodeWithText("Forecast").performClick()
        shot("forecast-easy-dark")
    }
}
