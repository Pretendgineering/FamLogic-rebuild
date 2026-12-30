package org.famlogic.core.ledger

import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope

/** The parts of Budget on Android, made together so they share one way to read a currency's decimals. Mine and the family's are separate models. */
class BudgetSuite(
    scope: CoroutineScope,
    ledgerBackend: () -> LedgerBackend?,
    budgetsBackend: () -> BudgetsBackend?,
    goalsBackend: () -> GoalsBackend?,
    billsBackend: () -> BillsBackend?,
    householdBillsBackend: () -> BillsBackend?,
    subscriptionsBackend: () -> SubscriptionsBackend?,
    householdSubscriptionsBackend: () -> SubscriptionsBackend?,
    forecastBackend: () -> ForecastBackend? = { null },
    householdForecastBackend: () -> ForecastBackend? = { null },
    onSignedOut: () -> Unit = {},
    today: () -> LocalDate = { LocalDate.now() },
) {
    val ledger = LedgerModel(ledgerBackend, scope, onSignedOut, today)
    private val digits = { c: String -> ledger.state.value.digits(c) }
    val budgets = BudgetsModel(budgetsBackend, scope, digits, onSignedOut, today)
    val goals = GoalsModel(goalsBackend, scope, digits, onSignedOut, today)
    val bills = BillsModel(billsBackend, scope, digits, onSignedOut, today)
    val familyBills = BillsModel(householdBillsBackend, scope, digits, onSignedOut, today)
    val subscriptions = SubscriptionsModel(subscriptionsBackend, scope, digits, onSignedOut, today)
    val familySubscriptions = SubscriptionsModel(householdSubscriptionsBackend, scope, digits, onSignedOut, today)

    val forecast = ForecastModel(forecastBackend, scope, digits, false, onSignedOut, today)
    val familyForecast = ForecastModel(householdForecastBackend, scope, digits, true, onSignedOut, today)

    fun open(groupId: String) {
        ledger.open(groupId); budgets.open(groupId); goals.open(groupId)
        bills.open(groupId); familyBills.open(groupId); subscriptions.open(groupId); familySubscriptions.open(groupId)
        forecast.open(groupId); familyForecast.open(groupId)
    }

    fun clear() {
        ledger.clear(); budgets.clear(); goals.clear(); bills.clear(); familyBills.clear(); subscriptions.clear(); familySubscriptions.clear(); forecast.clear(); familyForecast.clear()
    }

    companion object {
        /** A suite over fakes for tests and pictures; any backend left out reads as empty. */
        fun over(
            scope: CoroutineScope,
            ledger: LedgerBackend = NoLedgerBackend,
            budgets: BudgetsBackend = NoBudgetsBackend,
            goals: GoalsBackend = NoGoalsBackend,
            bills: BillsBackend = NoBillsBackend,
            familyBills: BillsBackend = NoBillsBackend,
            subscriptions: SubscriptionsBackend = NoSubscriptionsBackend,
            familySubscriptions: SubscriptionsBackend = NoSubscriptionsBackend,
            forecast: ForecastBackend = NoForecastBackend,
            familyForecast: ForecastBackend = NoForecastBackend,
            today: () -> LocalDate = { LocalDate.now() },
        ) = BudgetSuite(scope, { ledger }, { budgets }, { goals }, { bills }, { familyBills }, { subscriptions }, { familySubscriptions }, { forecast }, { familyForecast }, today = today)
    }
}
