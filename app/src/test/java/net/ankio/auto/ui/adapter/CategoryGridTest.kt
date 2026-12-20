package net.ankio.auto.ui.adapter

import org.ezbook.server.constant.BillType
import org.ezbook.server.db.model.CategoryModel
import org.junit.Assert.*
import org.junit.Test

class CategoryGridTest {
    private val type = BillType.Expend
    private fun category(id: String, parent: String = "-1") = CategoryModel().also {
        it.remoteBookId = "book"
        it.remoteId = id
        it.remoteParentId = parent
        it.type = type
        it.name = "Category $id"
    }

    private val roots = (1..11).map { category(it.toString()) }
    private val children = roots.map { category("child-${it.remoteId}", it.remoteId) }
    private fun grid(edit: Boolean = false, data: List<CategoryModel> = roots + children) =
        CategoryGrid(data, "book", type, if (edit) "Add" else null, "Other")

    @Test fun groupOnceWithCorrectBookTypeAndOrder() {
        val items = grid(data = listOf(
            category("foreign").apply { remoteBookId = "elsewhere" },
            category("other", "1").apply { type = BillType.Income },
            category("8"), category("4", "1"), category("1"), category("2", "1")
        ))
        assertEquals(listOf("8", "1"), items.parents.map { it.remoteId })
        assertEquals(listOf("4", "2"), items.childrenOf("1").map { it.remoteId })
        assertTrue(items.childrenOf("8").isEmpty())
        assertSame(items.parents, items.rows(items.parents.first(), 5))
    }

    @Test fun changingRowsNeverUsesThePreviousPanelOffset() {
        val picker = grid()
        for (columns in 2..5) {
            for (index in listOf(1, 4, 5, 9, 10, 0, 8)) {
                val result = picker.rows(roots[index], columns)
                val pos = minOf(roots.size, (index / columns + 1) * columns)
                val panel = result.single { it.isPanel() }
                assertEquals(pos, result.indexOf(panel))
                assertEquals(roots[index].remoteId, panel.remoteParentId)
                assertEquals(roots, result.filterNot { it.isPanel() })
            }
            assertEquals(roots, picker.rows(null, columns))
            assertEquals(roots, picker.rows(category("1"), columns))
        }
    }

    @Test fun editingAddsExactlyOneActionPerLevel() {
        val picker = grid(edit = true, data = roots + children.take(1))
        assertTrue(picker.parents.last().isAddBtn())
        assertEquals("-1", picker.parents.last().remoteParentId)
        assertSame(picker.parents, picker.rows(picker.parents.last(), 4))
        repeat(3) {
            val child = picker.childrenOf("1")
            assertEquals(2, child.size)
            assertEquals("1", child.single { it.isAddBtn() }.remoteParentId)
            assertTrue(picker.childrenOf("8").single().isAddBtn())
        }
        assertFalse(grid().childrenOf("1").any { it.isAddBtn() })
    }

    @Test fun emptyBookKeepsDefaultCategoryWithoutGhostChildren() {
        val picker = grid(data = listOf(category("orphan", "missing")))
        assertEquals("Other", picker.parents.single().name)
        assertEquals(type, picker.parents.single().type)
        assertSame(picker.parents, picker.rows(picker.parents.single(), 4))
    }
}
