package org.famlogic.feature.ledger

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import com.github.takahirom.roborazzi.captureRoboImage
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.famlogic.core.api.models.LedgerBudget
import org.famlogic.core.api.models.LedgerBudgetLine
import org.famlogic.core.api.models.LedgerBudgetReport
import org.famlogic.core.api.models.LedgerBudgetRequest
import org.famlogic.core.api.models.LedgerContributionRequest
import org.famlogic.core.api.models.LedgerFlows
import org.famlogic.core.api.models.LedgerGoal
import org.famlogic.core.api.models.LedgerGoalRequest
import org.famlogic.core.api.models.LedgerReportLine
import org.famlogic.core.ledger.BudgetsBackend
import org.famlogic.core.ledger.BudgetsModel
import org.famlogic.core.ledger.GoalsBackend
import org.famlogic.core.ledger.GoalsModel
import org.famlogic.core.ledger.LedgerModel
import org.famlogic.core.ledger.NoBudgetsBackend
import org.famlogic.core.ledger.NoGoalsBackend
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

class FakeBudgets : BudgetsBackend by NoBudgetsBackend {
    val log = mutableListOf<String>()
    val all = mutableListOf(
        LedgerBudget(id = "b1", name = "Cedar December", currency = "USD", period = LedgerBudget.Period.month, rollover = true, archived = false,
            lines = listOf(LedgerBudgetLine(categoryId = "c1", limit = 40000))),
    )
    override suspend fun budgets(groupId: String) = all.toList()
    override suspend fun report(groupId: String, budgetId: String) = LedgerBudgetReport(
        budgetId = budgetId, currency = "USD", start = "2026-12-01", end = "2026-12-31",
        lines = listOf(LedgerReportLine(categoryId = "c1", flow = LedgerReportLine.Flow.expense, limit = 40000, carry = 1500, available = 41500, actual = 43210, left = -1710)),
        planned = LedgerFlows(expense = 40000, income = 0), actual = LedgerFlows(expense = 43210, income = 0), unassigned = LedgerFlows(expense = 999, income = 0),
    )
    override suspend fun create(groupId: String, request: LedgerBudgetRequest) { log += "create ${request.name} ${request.currency} ${request.period.value} ${request.rollover} " + request.lines.joinToString { "${it.categoryId}=${it.limit}" } }
    override suspend fun update(groupId: String, budgetId: String, request: LedgerBudgetRequest) { log += "update $budgetId archived=${request.archived}" }
    override suspend fun delete(groupId: String, budgetId: String) { log += "delete $budgetId"; all.removeAll { it.id == budgetId } }
}

class FakeGoals : GoalsBackend by NoGoalsBackend {
    val log = mutableListOf<String>()
    val all = mutableListOf(
        LedgerGoal(id = "g1", name = "Lake trip", currency = "USD", target = 120000, archived = false, saved = 30000, remaining = 90000, permille = 250, reached = false, deadline = "2027-03-31", plan = listOf(30000, 30000, 30000)),
    )
    override suspend fun goals(groupId: String) = all.toList()
    override suspend fun create(groupId: String, request: LedgerGoalRequest) { log += "goal ${request.name} ${request.currency} ${request.target} ${request.deadline}" }
    override suspend fun contribute(groupId: String, goalId: String, request: LedgerContributionRequest) { log += "put $goalId ${request.amount} ${request.date}" }
    override suspend fun delete(groupId: String, goalId: String) { log += "delete $goalId"; all.removeAll { it.id == goalId } }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h2400dp-xxhdpi")
class BudgetsGoalsTest {
    @get:Rule val rule = createComposeRule()
    private val out = File(System.getenv("FAMLOGIC_SHOTS") ?: "build/screenshots")
    private fun shot(name: String) { out.mkdirs(); rule.onRoot().captureRoboImage(File(out, "ledger-$name.png").path) }
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val today = { LocalDate.of(2026, 12, 24) }

    private class Rig(val ledger: LedgerModel, val budgets: BudgetsModel, val goals: GoalsModel, val b: FakeBudgets, val g: FakeGoals, val l: FakeLedger)

    private fun rig(): Rig {
        val l = FakeLedger(); val b = FakeBudgets(); val g = FakeGoals()
        val ledger = LedgerModel({ l }, scope, today = today)
        val digits = { c: String -> ledger.state.value.digits(c) }
        val budgets = BudgetsModel({ b }, scope, digits, today = today)
        val goals = GoalsModel({ g }, scope, digits, today = today)
        ledger.open("g1"); budgets.open("g1"); goals.open("g1")
        return Rig(ledger, budgets, goals, b, g, l)
    }

    @Test fun aBudgetShowsPlanAgainstWhatHappenedAndWhenItIsOver() {
        val r = rig()
        rule.setContent { FamTheme(UiPrefs()) { LedgerCard(r.ledger, r.budgets, r.goals) } }
        rule.onNodeWithText("Budgets").performClick()
        rule.onNodeWithText("Cedar December").assertExists()
        rule.onNodeWithText("Monthly, unspent money carries over, in USD").assertExists()
        rule.onNodeWithText("Planned 400.00 USD out, 0.00 USD in").assertExists()
        rule.onNodeWithText("Actual 432.10 USD out, 0.00 USD in").assertExists()
        rule.onNodeWithText("Not in any category: 9.99 USD out", substring = true).assertExists()
        rule.onNodeWithText("Plan 400.00 USD plus 15.00 USD carried, spent 432.10 USD, over by 17.10 USD", substring = true).assertExists()
        shot("budgets-phone")
    }

    @Test fun addingABudgetReadsEveryLimitExactlyAndNeedsAtLeastOneCategory() {
        val r = rig()
        rule.setContent { FamTheme(UiPrefs()) { LedgerCard(r.ledger, r.budgets, r.goals) } }
        rule.onNodeWithText("Budgets").performClick()
        rule.onNodeWithText("Add a budget").performClick()
        rule.onNodeWithContentDescription("Budget name").performTextReplacement("Cedar January")
        assertTrue(!r.budgets.canSave(r.budgets.state.value.form))
        rule.onNodeWithContentDescription("Plan Groceries").performClick()
        rule.onNodeWithContentDescription("Limit for Groceries in USD").performTextReplacement("350.50")
        rule.onNodeWithContentDescription("Unspent money carries over").performClick()
        shot("add-budget-phone")
        rule.onNodeWithText("Add the budget").performClick()
        assertEquals(listOf("create Cedar January USD month true c1=35050"), r.b.log)
    }

    @Test fun aLimitWithTooManyDecimalsSavesNothing() {
        val r = rig()
        r.budgets.start("USD")
        r.budgets.edit(r.budgets.state.value.form!!.copy(name = "Odd", limits = mapOf("c1" to "10.999")))
        r.budgets.save()
        assertEquals("Every limit needs an amount above zero, such as 400 or 400.00.", r.budgets.state.value.error)
        assertTrue(r.b.log.isEmpty())
    }

    @Test fun aBudgetCanBeArchivedAndDeleted() {
        val r = rig()
        rule.setContent { FamTheme(UiPrefs()) { LedgerCard(r.ledger, r.budgets, r.goals) } }
        rule.onNodeWithText("Budgets").performClick()
        rule.onNodeWithText("Archive").performClick()
        rule.onNodeWithText("Delete this budget").performClick()
        assertEquals(listOf("update b1 archived=true", "delete b1"), r.b.log)
    }

    @Test fun aNewCategoryCanBeMadeWhileBuildingABudget() {
        val r = rig()
        rule.setContent { FamTheme(UiPrefs()) { LedgerCard(r.ledger, r.budgets, r.goals) } }
        rule.onNodeWithText("Budgets").performClick()
        rule.onNodeWithText("Add a budget").performClick()
        rule.onNodeWithContentDescription("New category name").performTextReplacement("Fuel")
        rule.onNodeWithText("Add the category").performClick()
        assertEquals(listOf("category Fuel expense"), r.l.log)
    }

    @Test fun goalsShowProgressAndAnExactMonthlyPlan() {
        val r = rig()
        rule.setContent { FamTheme(UiPrefs()) { LedgerCard(r.ledger, r.budgets, r.goals) } }
        rule.onNodeWithText("Goals").performClick()
        rule.onNodeWithText("Lake trip").assertExists()
        rule.onNodeWithText("Saved 300.00 USD of 1,200.00 USD, 25%").assertExists()
        rule.onNodeWithText("By 2027-03-31").assertExists()
        rule.onNodeWithText("Each month left: 300.00 USD, 300.00 USD, 300.00 USD").assertExists()
        shot("goals-phone")
    }

    @Test fun addingAGoalAndPuttingMoneyByAreReadExactly() {
        val r = rig()
        rule.setContent { FamTheme(UiPrefs()) { LedgerCard(r.ledger, r.budgets, r.goals) } }
        rule.onNodeWithText("Goals").performClick()
        rule.onNodeWithText("Add a goal").performClick()
        rule.onNodeWithContentDescription("Goal name").performTextReplacement("New bikes")
        rule.onNodeWithContentDescription("Target in USD").performTextReplacement("899.99")
        rule.onNodeWithText("Add the goal").performClick()
        rule.onNodeWithText("Put money toward Lake trip").performClick()
        rule.onNodeWithContentDescription("Amount in USD").performTextReplacement("50.25")
        rule.onNodeWithText("Put it by").performClick()
        assertEquals(listOf("goal New bikes USD 89999 null", "put g1 5025 2026-12-24"), r.g.log)
    }

    @Test fun aBadGoalAmountSavesNothing() {
        val r = rig()
        r.goals.startAdd("USD")
        r.goals.edit(r.goals.state.value.form.let { it as org.famlogic.core.ledger.GoalForm.Add }.copy(name = "X", target = "0"))
        r.goals.save()
        assertEquals("Enter a target above zero, such as 1200 or 1200.00.", r.goals.state.value.error)
        assertTrue(r.g.log.isEmpty())
    }

    @Test fun aGoalCanBeDeleted() {
        val r = rig()
        rule.setContent { FamTheme(UiPrefs()) { LedgerCard(r.ledger, r.budgets, r.goals) } }
        rule.onNodeWithText("Goals").performClick()
        rule.onNodeWithText("Delete Lake trip").performClick()
        assertEquals(listOf("delete g1"), r.g.log)
    }

    @Test fun picturesInEasyDarkAndLargeScreen() {
        val r = rig()
        rule.setContent { FamTheme(UiPrefs(mode = UiMode.Easy, scheme = SchemePref.Dark)) { LedgerCard(r.ledger, r.budgets, r.goals) } }
        rule.onNodeWithText("Budgets").performClick()
        shot("budgets-easy-dark")
    }
}
