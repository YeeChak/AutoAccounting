package net.ankio.auto.ui.dialog

import org.ezbook.server.db.model.CurrencyModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CurrencyChoicesTest {
    private val source = listOf("CNY", "EUR", "USD", "JPY").map { CurrencyModel(code = it) }
    private val names = mapOf("EUR" to "欧元", "USD" to "美元")
    private fun search(query: String, selected: Set<String> = emptySet()) =
        currencyChoices(source, selected, query, names::get).map { it.code }

    @Test
    fun clearOrEditAfterEmptySearchRecoversRows() {
        assertTrue(search("zzzz").isEmpty())
        assertEquals(listOf("EUR"), search("  Eur "))
        assertEquals(listOf("EUR", "USD"), search("元"))
        assertEquals(source.map { it.code }, search("  "))
    }

    @Test
    fun searchRetainsSelectionAndOriginalOrderWithinEachGroup() {
        val selected = setOf("JPY", "USD")
        assertEquals(listOf("USD", "EUR"), search("元", selected))
        assertEquals(listOf("USD", "JPY", "CNY", "EUR"), search("", selected))
    }
}
