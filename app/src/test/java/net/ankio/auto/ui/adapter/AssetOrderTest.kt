package net.ankio.auto.ui.adapter

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Test

class AssetOrderTest {
    private val accounts = listOf("cash", "card", "wallet", "campus")

    @Test fun walletStartsFirstOnlyOnce() {
        val initial = AssetOrder().reconcile(accounts, "wallet")
        assertEquals(listOf("wallet", "cash", "card", "campus"), initial.displayed())
        val manual = initial.reorder(accounts)
        assertEquals(accounts, manual.reconcile(accounts.reversed(), "wallet").displayed())
    }

    @Test fun syncPreservesOrderAndPinsAndAppendsNewAccounts() {
        val state = AssetOrder(accounts).toggle("card").toggle("wallet")
        val restored = Gson().fromJson(Gson().toJson(state), AssetOrder::class.java)
        val next = restored.reconcile(listOf("new", "campus", "wallet", "cash"), null)
        assertEquals(listOf("wallet", "cash", "campus", "new"), next.displayed())
        assertEquals(listOf("wallet"), next.pinned)
        assertEquals(listOf("cash", "wallet", "campus", "new"), next.toggle("wallet").displayed())
    }

    @Test fun filteredDragLeavesOtherSlotsAndHiddenPinsAlone() {
        val state = AssetOrder(accounts).toggle("card")
        val sorted = state.reorder(listOf("campus", "cash"))
        assertEquals(listOf("card", "campus", "wallet", "cash"), sorted.displayed())
        assertEquals(listOf("campus", "card", "wallet", "cash"), sorted.toggle("card").displayed())
    }

    @Test fun pinnedDragDoesNotReplaceRegularOrder() {
        val state = AssetOrder(accounts).toggle("card").toggle("campus")
        val sorted = state.reorder(listOf("card", "campus", "wallet", "cash"))
        assertEquals(listOf("card", "campus", "wallet", "cash"), sorted.displayed())
        assertEquals(listOf("wallet", "card", "cash", "campus"), sorted.order)
    }
}
