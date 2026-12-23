package net.ankio.auto.adapter.ezbookkeeping

import org.junit.Assert.*
import org.junit.Test

class EzBalanceTest {
    private val cash = EzAccount("1", "Cash", "0", 1, 1, "CNY", balance = "1234")
    private val account = EzBalance.from(listOf(cash)).single()

    @Test fun adjustmentStoresSignedDifferenceAndExpectedBalance() {
        val request = account.request(account.delta("0"), null, "")
        assertEquals(1, request.type)
        assertEquals(-1234L, request.sourceAmount)
        assertEquals("1234", request.expectedBalance)
        assertEquals("0", request.categoryId)
    }

    @Test fun liabilityPaymentIsIncomeAndDebtIncreaseIsExpense() {
        val debt = EzBalance.from(listOf(cash.copy(isLiability = true, balance = "-1234"))).single()
        assertEquals(1234L, debt.displayed)
        val category = EzCachedCategory("3", "A", "2", "B", 1, 0)
        assertEquals(2, debt.request(debt.delta("10"), category, "").type)
        val expense = debt.request(debt.delta("12.35"), category.copy(type = 2), "")
        assertEquals(3, expense.type)
        assertEquals(1L, expense.sourceAmount)
    }

    @Test fun creditCycleDoesNotChangeTotalOrCalibration() {
        val cycle = EzCreditCycle("2026-12-25", "2027-01-25", "2000", "700")
        val debt = cash.copy(isLiability = true, balance = "-2700", creditCycle = cycle)
        val row = EzBalance.from(listOf(debt)).single()
        assertEquals(cycle, row.cycle)
        assertEquals(2700L, row.displayed)
        assertEquals(0L, row.delta("27"))
        assertNull(account.cycle)
    }

    @Test fun rejectRoundingAndOverflow() {
        for (input in listOf("", "1.234", "1e6", "99999999999999999999")) {
            assertTrue(runCatching { account.delta(input) }.isFailure)
        }
        assertEquals(0L, account.delta("12.34"))
    }

    @Test fun balancesFollowPickerAcrossCurrenciesAndAppendUnknownAccounts() {
        val balances = EzBalance.from(listOf(cash, cash.copy(id = "2", currency = "USD"),
            cash.copy(id = "3", name = "微信零钱")))
        assertEquals("3", balances.inLocalOrder(emptyList()).first().account.id)
        assertEquals(listOf("2", "3", "1"), balances.inLocalOrder(listOf("2", "3")).map { it.account.id })
    }

    @Test fun visibleChildrenOnly() {
        val parent = cash.copy(type = 2, subAccounts = listOf(cash.copy(id = "2", parentId = "1")))
        assertEquals("2", EzBalance.from(listOf(parent, cash.copy(id = "3", hidden = true))).single().account.id)
    }
}
