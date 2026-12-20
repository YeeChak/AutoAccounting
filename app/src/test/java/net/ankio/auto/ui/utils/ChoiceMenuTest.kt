package net.ankio.auto.ui.utils

import net.ankio.auto.R
import net.ankio.auto.ui.theme.TileTone
import org.ezbook.server.constant.BillType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class ChoiceMenuTest {
    @Test
    fun allIsSelectableAndDistinctFromNoSelection() {
        val menu = ChoiceMenu(linkedMapOf("全部" to null, "已匹配" to true, "未匹配" to false))
        assertEquals(-1, menu.checkedIndex)
        menu.select(false)
        assertEquals(2, menu.checkedIndex)
        assertEquals(ChoiceMenu.Item<Boolean?>("全部", null), menu.choose(0))
        assertEquals(0, menu.checkedIndex)
        assertNull(menu.choose(-1))
        assertNull(menu.choose(3))
        assertEquals(0, menu.checkedIndex)
        menu.select(null)
        assertEquals(0, menu.checkedIndex)
    }

    @Test
    fun commandsHaveNoImplicitDefaultAndKeepTheirOriginalOrder() {
        val commands = linkedMapOf("编辑" to "edit", "删除" to "delete")
        val menu = ChoiceMenu(commands)
        commands.clear()
        assertEquals("edit", menu.choose(0)?.value)
        assertEquals("delete", menu.choose(1)?.value)
        assertEquals(-1, menu.checkedIndex)
        menu.select("unknown")
        assertEquals(-1, menu.checkedIndex)
    }

    @Test
    fun staysInsideSplitWindowAndMirrorsOffsets() {
        assertEquals(MenuBounds(200, 0), MenuBounds.fit(200, 0, 360, 32, 88, 12, false))
        assertEquals(MenuBounds(200, -140), MenuBounds.fit(200, 0, 360, 288, 48, 12, false))
        assertEquals(MenuBounds(200, 140), MenuBounds.fit(200, 0, 360, 24, 48, 12, true))
        assertEquals(MenuBounds(176, -4), MenuBounds.fit(600, 150, 350, 166, 110, 12, false))
        for (size in listOf(0, 12, 137, 317, 1080)) {
            for (rtl in listOf(true, false)) {
                val bounds = MenuBounds.fit(480, 100, 100 + size, 100, 60, 16, rtl)
                val left = 100 + bounds.offset + if (rtl) 60 - bounds.width else 0
                assertFalse(bounds.width < 1 || left < 100 || left + bounds.width > 100 + size.coerceAtLeast(1))
            }
        }
    }

    @Test
    fun expenseColorAndDirectionSettingsAreIndependent() {
        for (expenseRed in listOf(true, false)) for (up in listOf(true, false)) {
            val expense = billMenuSymbol(BillType.Expend, expenseRed, up)
            val income = billMenuSymbol(BillType.Income, expenseRed, up)
            assertEquals(if (expenseRed) TileTone.Rose else TileTone.Green, expense.tone)
            assertEquals(if (expenseRed) TileTone.Green else TileTone.Rose, income.tone)
            assertEquals(if (up) R.drawable.aa_move_up else R.drawable.aa_move_down, income.icon)
            assertEquals(if (up) R.drawable.aa_move_down else R.drawable.aa_move_up, expense.icon)
            assertEquals(MenuSymbol(R.drawable.aa_transfer), billMenuSymbol(BillType.Transfer, expenseRed, up))
        }
    }
}
