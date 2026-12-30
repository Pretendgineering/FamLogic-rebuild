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
import org.famlogic.core.api.models.LedgerBill
import org.famlogic.core.api.models.LedgerBillMarkRequest
import org.famlogic.core.api.models.LedgerBillOccurrence
import org.famlogic.core.api.models.LedgerBillPayment
import org.famlogic.core.api.models.LedgerBillPaymentRequest
import org.famlogic.core.api.models.LedgerBillRequest
import org.famlogic.core.api.models.LedgerBillTerms
import org.famlogic.core.api.models.LedgerSubscription
import org.famlogic.core.api.models.LedgerSubscriptionRequest
import org.famlogic.core.api.models.LedgerSubscriptionTotal
import org.famlogic.core.ledger.BillsBackend
import org.famlogic.core.ledger.BudgetSuite
import org.famlogic.core.ledger.NoBillsBackend
import org.famlogic.core.ledger.NoSubscriptionsBackend
import org.famlogic.core.ledger.SubscriptionsBackend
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

class FakeBills(val refuse: Boolean = false) : BillsBackend by NoBillsBackend {
    val log = mutableListOf<String>()
    private fun check() { if (refuse) throw ShellProblem("Budget is off for this group, or you do not have a ledger here.") }
    val occ = mutableListOf(
        LedgerBillOccurrence(billId = "b1", name = "Rent", currency = "USD", date = "2026-12-28", expected = 120000, variable = false, paid = 40000, outstanding = 80000,
            status = LedgerBillOccurrence.Status.partial, overdue = false, autopay = false, payee = "Cedar Lane Homes",
            payments = listOf(LedgerBillPayment(id = "p1", billId = "b1", occurrence = "2026-12-28", date = "2026-12-20", amount = 40000, linked = true, note = "First half"))),
        LedgerBillOccurrence(billId = "b2", name = "Water", currency = "USD", date = "2026-12-15", expected = 0, variable = true, paid = 0, outstanding = 0,
            status = LedgerBillOccurrence.Status.overdue, overdue = true, autopay = false, payments = emptyList()),
    )
    override suspend fun occurrences(groupId: String): List<LedgerBillOccurrence> { check(); return occ.toList() }
    override suspend fun bills(groupId: String): List<LedgerBill> { check(); return listOf(LedgerBill(id = "b1", name = "Rent", currency = "USD", autopay = false, graceDays = 3, dueSoonDays = 7, archived = false, terms = listOf(LedgerBillTerms(from = "2026-01-01", start = "2026-01-28", amount = 120000, variable = false, rule = "FREQ=MONTHLY")))) }
    val chores = mutableListOf<String>()
    var who: List<Pair<String, String>> = emptyList()
    override suspend fun people(groupId: String) = who
    val edits = mutableListOf<String>()
    override suspend fun update(groupId: String, billId: String, request: LedgerBillRequest) { edits += "$billId ${request.name} ${request.amount} ${request.rule} from=${request.effectiveFrom} chore=${request.choreLead} ${request.choreAssignees} auto=${request.autopay} cur=${request.currency}" }
    override suspend fun create(groupId: String, request: LedgerBillRequest) { chores += "${request.choreLead} ${request.choreAssignees}"; log += "bill ${request.name} ${request.currency} ${request.amount} ${request.variable} ${request.start} ${request.rule}" }
    override suspend fun delete(groupId: String, billId: String) { log += "delete $billId" }
    override suspend fun pay(groupId: String, billId: String, request: LedgerBillPaymentRequest) { log += "pay $billId ${request.occurrence} ${request.amount} ${request.date} ${request.newEntry?.accountId}" }
    override suspend fun unpay(groupId: String, billId: String, paymentId: String) { log += "unpay $billId $paymentId" }
    override suspend fun mark(groupId: String, billId: String, date: String, request: LedgerBillMarkRequest) { log += "mark $billId $date ${request.state?.value}" }
}

class FakeSubs : SubscriptionsBackend by NoSubscriptionsBackend {
    val log = mutableListOf<String>()
    val all = mutableListOf(
        LedgerSubscription(id = "s1", name = "Lake Music", currency = "USD", cycle = LedgerSubscription.Cycle.monthly, amount = 999, renews = "2026-12-05", state = LedgerSubscription.State.keep,
            review = LedgerSubscription.Review.none, prices = emptyList(), nextRenewal = "2027-01-05", annual = 11988, monthly = 999, flags = listOf(LedgerSubscription.Flags.renews_soon), provider = "Lake Audio"),
    )
    override suspend fun subscriptions(groupId: String) = all.toList() to listOf(LedgerSubscriptionTotal(currency = "USD", count = 1, annual = 11988, monthly = 999, savings = 0))
    override suspend fun create(groupId: String, request: LedgerSubscriptionRequest) { log += "sub ${request.name} ${request.currency} ${request.cycle.value} ${request.amount} ${request.renews}" }
    override suspend fun update(groupId: String, id: String, request: LedgerSubscriptionRequest) { log += "update $id state=${request.state?.value} reviewed=${request.reviewed}" }
    override suspend fun delete(groupId: String, id: String) { log += "delete $id" }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h2400dp-xxhdpi")
class BillsSubscriptionsTest {
    @get:Rule val rule = createComposeRule()
    private val out = File(System.getenv("FAMLOGIC_SHOTS") ?: "build/screenshots")
    private fun shot(name: String) { out.mkdirs(); rule.onRoot().captureRoboImage(File(out, "ledger-$name.png").path) }
    private val scope = CoroutineScope(Dispatchers.Unconfined)

    private fun suite(bills: FakeBills = FakeBills(), family: FakeBills = FakeBills(refuse = true), subs: FakeSubs = FakeSubs(), l: FakeLedger = FakeLedger()) =
        BudgetSuite.over(scope, ledger = l, bills = bills, familyBills = family, subscriptions = subs, today = { LocalDate.of(2026, 12, 24) }).also { it.open("g1") }

    @Test fun billsShowWhatIsDueWhatWasPaidAndWhatIsLate() {
        val s = suite()
        rule.setContent { FamTheme(UiPrefs()) { LedgerCard(s) } }
        rule.onNodeWithText("Bills").performScrollTo().performClick()
        rule.onNodeWithText("Rent, Part paid").assertExists()
        rule.onNodeWithText("2026-12-28, Cedar Lane Homes: 1,200.00 USD, 400.00 USD paid, 800.00 USD to go").assertExists()
        rule.onNodeWithText("Paid 400.00 USD on 2026-12-20: First half").assertExists()
        rule.onNodeWithText("Water, Overdue").assertExists()
        rule.onNodeWithText("2026-12-15: amount changes").assertExists()
        shot("bills-phone")
    }

    @Test fun payingABillReadsTheAmountExactlyAndCanRecordItInAnAccount() {
        val b = FakeBills()
        val s = suite(bills = b)
        rule.setContent { FamTheme(UiPrefs()) { LedgerCard(s) } }
        rule.onNodeWithText("Bills").performScrollTo().performClick()
        rule.onNodeWithText("Pay Rent, 2026-12-28").performClick()
        rule.onNodeWithContentDescription("Amount in USD").performTextReplacement("800.00")
        rule.onNodeWithText("In Cedar checking").performClick()
        shot("pay-bill-phone")
        rule.onNodeWithText("Record the payment").performClick()
        assertEquals(listOf("pay b1 2026-12-28 80000 2026-12-24 a1"), b.log)
    }

    @Test fun aBillCanBeSkippedDisputedClearedAndAPaymentRemoved() {
        val b = FakeBills()
        val s = suite(bills = b)
        rule.setContent { FamTheme(UiPrefs()) { LedgerCard(s) } }
        rule.onNodeWithText("Bills").performScrollTo().performClick()
        rule.onNodeWithText("Skip Water, 2026-12-15").performClick()
        rule.onNodeWithText("Dispute Rent, 2026-12-28").performClick()
        rule.onNodeWithText("Remove the 400.00 USD payment on 2026-12-20").performClick()
        assertEquals(listOf("mark b2 2026-12-15 skipped", "mark b1 2026-12-28 disputed", "unpay b1 p1"), b.log)
    }

    @Test fun addingABillMakesTheAmountExactAndANonsenseAmountSavesNothing() {
        val b = FakeBills()
        val s = suite(bills = b)
        rule.setContent { FamTheme(UiPrefs()) { LedgerCard(s) } }
        rule.onNodeWithText("Bills").performScrollTo().performClick()
        rule.onNodeWithText("Add a bill").performClick()
        rule.onNodeWithContentDescription("Bill name").performTextReplacement("Internet")
        rule.onNodeWithContentDescription("Amount in USD").performTextReplacement("59.9")
        rule.onNodeWithText("Add the bill").performClick()
        assertEquals(listOf("bill Internet USD 5990 false 2026-12-24 FREQ=MONTHLY"), b.log)
        s.bills.startAdd("USD")
        s.bills.edit((s.bills.state.value.form as org.famlogic.core.ledger.BillForm.Add).copy(name = "Odd", amount = "1.234"))
        s.bills.save()
        assertTrue(s.bills.state.value.error.startsWith("Enter the amount as a plain number"))
        assertEquals(1, b.log.size)
    }

    @Test fun aBillCanMakeAChoreAheadOfEachDueDateAndAskWhoItIsFor() {
        val mine = FakeBills()
        val family = FakeBills().apply { who = listOf("m-g1" to "Mira", "m-2" to "Jonas") }
        val s = suite(bills = mine, family = family)
        rule.setContent { FamTheme(UiPrefs()) { LedgerCard(s) } }
        rule.onNodeWithText("Bills").performScrollTo().performClick()
        rule.onNodeWithText("Add a bill").performClick()
        rule.onNodeWithContentDescription("Bill name").performTextReplacement("Internet")
        rule.onNodeWithContentDescription("Amount in USD").performTextReplacement("60")
        rule.onNodeWithText("Who the chore is for").assertDoesNotExist()
        rule.onNodeWithText("1 week before").performClick()
        rule.onNodeWithText("The chore is private to you. Finishing it never marks the bill paid.").assertExists()
        shot("bill-chore-phone")
        rule.onNodeWithText("Add the bill").performClick()
        assertEquals(listOf("7 null"), mine.chores)
        // The family's bills name who the chore is for.
        s.familyBills.startAdd("USD")
        rule.waitForIdle()
        s.familyBills.edit((s.familyBills.state.value.form as org.famlogic.core.ledger.BillForm.Add).copy(name = "Water", amount = "30", choreLead = 3, choreWho = setOf("m-2")))
        s.familyBills.save()
        rule.waitForIdle()
        assertEquals(listOf("3 [m-2]"), family.chores)
        assertEquals(listOf(Pair("m-g1", "Mira"), Pair("m-2", "Jonas")), s.familyBills.state.value.people)
    }

    @Test fun aBillCanBeChangedFromADateAndItsChoreCleared() {
        val b = FakeBills()
        val s = suite(bills = b)
        rule.setContent { FamTheme(UiPrefs()) { LedgerCard(s) } }
        rule.onNodeWithText("Bills").performScrollTo().performClick()
        rule.onNodeWithText("Change Rent").performClick()
        rule.onNodeWithText("Change a bill").assertExists()
        rule.onNodeWithContentDescription("Amount in USD").performTextReplacement("1250")
        rule.onNodeWithText("Earlier months keep what they had.").assertExists()
        rule.onNodeWithText("1 week before").performClick()
        shot("change-bill-phone")
        rule.onNodeWithText("Save the bill").performClick()
        rule.waitForIdle()
        assertEquals(listOf("b1 Rent 125000 FREQ=MONTHLY from=2026-12-24 chore=7 [] auto=false cur=null"), b.edits)
        s.bills.startEdit(s.bills.state.value.bills.first())
        s.bills.edit((s.bills.state.value.form as org.famlogic.core.ledger.BillForm.Add).copy(choreLead = 0))
        s.bills.save()
        rule.waitForIdle()
        assertEquals("b1 Rent 120000 FREQ=MONTHLY from=2026-12-24 chore=0 [] auto=false cur=null", b.edits.last())
    }

    @Test fun theFamilysBillsSayPlainlyWhenThePersonMayNotSeeThem() {
        val s = suite(family = FakeBills(refuse = true))
        rule.setContent { FamTheme(UiPrefs()) { LedgerCard(s) } }
        rule.onNodeWithText("Bills").performScrollTo().performClick()
        rule.onNodeWithText("The family's").performClick()
        rule.onNodeWithText("The family's bills are not available to you. A Group Admin can change who sees them.").assertExists()
        shot("family-bills-refused-phone")
    }

    @Test fun subscriptionsShowTheYearlyCostPerCurrencyAndFlags() {
        val s = suite()
        rule.setContent { FamTheme(UiPrefs()) { LedgerCard(s) } }
        rule.onNodeWithText("Subscriptions").performScrollTo().performClick()
        rule.onNodeWithText("Lake Music, Keep").assertExists()
        rule.onNodeWithText("Every month, 9.99 USD, next renewal 2027-01-05").assertExists()
        rule.onNodeWithText("119.88 USD a year").assertExists()
        rule.onNodeWithText("1 in USD: 119.88 USD a year, about 9.99 USD a month").assertExists()
        rule.onNodeWithText("Renews soon").assertExists()
        shot("subscriptions-phone")
    }

    @Test fun aSubscriptionCanBeAddedLookedOverChangedAndDeleted() {
        val sub = FakeSubs()
        val s = suite(subs = sub)
        rule.setContent { FamTheme(UiPrefs()) { LedgerCard(s) } }
        rule.onNodeWithText("Subscriptions").performScrollTo().performClick()
        rule.onNodeWithText("Add a subscription").performClick()
        rule.onNodeWithContentDescription("Subscription name").performTextReplacement("Cedar Video")
        rule.onNodeWithContentDescription("Price in USD").performTextReplacement("12.99")
        rule.onNodeWithText("Add the subscription").performClick()
        rule.onNodeWithText("I looked over Lake Music").performClick()
        rule.onNodeWithText("Plan to cancel Lake Music").performClick()
        rule.onNodeWithText("Delete Lake Music").performClick()
        assertEquals(listOf("sub Cedar Video USD monthly 1299 2026-12-24", "update s1 state=keep reviewed=true", "update s1 state=plan_to_cancel reviewed=false", "delete s1"), sub.log)
    }

    @Test fun picturesInEasyAndDark() {
        val s = suite()
        rule.setContent { FamTheme(UiPrefs(mode = UiMode.Easy, scheme = SchemePref.Dark)) { LedgerCard(s) } }
        rule.onNodeWithText("Bills").performClick()
        shot("bills-easy-dark")
    }
}
