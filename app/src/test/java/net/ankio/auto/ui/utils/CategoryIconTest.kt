package net.ankio.auto.ui.utils

import org.ezbook.server.constant.BillType
import org.ezbook.server.db.model.CategoryModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class CategoryIconTest {
    @Test
    fun mealAndTravelChoicesHaveDistinctSymbols() {
        assertEquals(CategoryIcon.Breakfast, CategoryIcon.forName("早饭"))
        assertEquals(CategoryIcon.Lunch, CategoryIcon.forName(" 食品餐饮 - 午餐 "))
        assertEquals(CategoryIcon.Dinner, CategoryIcon.forName("餐饮／晚餐"))
        assertEquals(CategoryIcon.Bus, CategoryIcon.forName("交通出行 → 公共交通"))
        assertEquals(CategoryIcon.Taxi, CategoryIcon.forName("交通/网约车"))
        assertEquals(CategoryIcon.Rail, CategoryIcon.forName("出行交通 › 火车高铁"))
        assertEquals(CategoryIcon.Transfer, CategoryIcon.forName("转账"))
        assertEquals(CategoryIcon.entries.size, CategoryIcon.entries.distinctBy { it.drawable }.size)
    }

    @Test
    fun namesAreExactAndUnknownChildrenUseTheParent() {
        assertEquals(CategoryIcon.Allowance, CategoryIcon.forName("家庭支持-生活费"))
        assertEquals(CategoryIcon.Support, CategoryIcon.forName("额外资助", "家庭支持"))
        assertEquals(CategoryIcon.Family, CategoryIcon.forName("家庭支持 > 未细分"))
        assertEquals(CategoryIcon.Dining, CategoryIcon.forName("其他", "餐饮"))
        assertEquals(CategoryIcon.Ai, CategoryIcon.forName("AI服务"))
        assertEquals(CategoryIcon.Lunch, CategoryIcon.forName("LuNcH"))
        assertEquals(CategoryIcon.Other, CategoryIcon.forName("午餐以外"))
        assertEquals(CategoryIcon.Other, CategoryIcon.forName(null))
    }

    @Test
    fun indexDisambiguatesIdenticallyNamedChildrenWithoutGuessing() {
        val meals = row("1", "餐饮")
        val travel = row("2", "交通")
        val one = row("3", "其他", "1")
        val two = row("4", "其他", "2")
        val lunch = row("5", "午餐", "1")
        val index = CategoryIndex(listOf(meals, travel, one, two, lunch))
        assertSame(meals, index.find("餐饮"))
        assertSame(lunch, index.find(" 午餐 "))
        assertSame(one, index.find("餐饮 - 其他"))
        assertSame(two, index.find("交通／其他"))
        assertNull(index.find("其他"))
        assertNull(index.find("家庭支持 - 午餐"))
    }

    @Test
    fun preferenceFollowsRemoteIdAndStaysLocalToBookTypeAndConfiguration() {
        val item = row("50", "午餐")
        val key = LocalCategoryIcons.keyOf("first", item)
        item.id = 999
        item.name = "中饭"
        assertEquals(key, LocalCategoryIcons.keyOf("first", item))
        assertNotEquals(key, LocalCategoryIcons.keyOf("other", item))
        item.type = BillType.Income
        assertNotEquals(key, LocalCategoryIcons.keyOf("first", item))
        item.type = BillType.Expend
        item.remoteBookId = "other"
        assertNotEquals(key, LocalCategoryIcons.keyOf("first", item))
        assertNotEquals(LocalCategoryIcons.keyOf("a:b", item.apply { remoteBookId = "c" }),
            LocalCategoryIcons.keyOf("a", item.apply { remoteBookId = "b:c" }))
    }

    @Test
    fun nonCategoryRowsCannotReceivePreferences() {
        for (id in listOf("-9998", "-9999", "")) {
            assertNull(LocalCategoryIcons.keyOf("scope", row(id, "placeholder")))
        }
        val sample = row("20", "sample").apply { remoteBookId = "" }
        assertNull(LocalCategoryIcons.keyOf("scope", sample))
        val local = row("", "local").apply { id = 20L }
        assertNotEquals(LocalCategoryIcons.keyOf("scope", local),
            LocalCategoryIcons.keyOf("scope", row("20", "remote")))
    }

    private fun row(remote: String, title: String, parent: String = "-1") = CategoryModel().apply {
        name = title
        remoteBookId = "book"
        remoteId = remote
        remoteParentId = parent
        type = BillType.Expend
    }
}
