package net.ankio.auto.service

import org.ezbook.server.ai.tools.promptLabels
import org.ezbook.server.constant.BillType
import org.ezbook.server.db.dao.PromptCategory
import org.ezbook.server.db.dao.changedSettings
import org.ezbook.server.db.model.BillInfoModel
import org.ezbook.server.db.model.SettingModel
import org.ezbook.server.server.analysisParams
import org.ezbook.server.server.categoryRuleKey
import org.ezbook.server.server.monthBounds
import org.ezbook.server.tools.DuplicateDetector
import org.ezbook.server.tools.categoryMemoryKey
import org.junit.Assert.*
import org.junit.Test
import java.util.Calendar

class LocalAccountingTest {
    @Test fun snapshotWritesOnlyMissingAndChangedKeysIncludingEmptyStrings() {
        val stored = (1..100).map { SettingModel().apply { id = it; key = "k$it"; value = "old" } }
        val prefs = stored.take(99).associate { it.key to it.value }
        assertTrue(changedSettings(stored, prefs).isEmpty())
        val changes = changedSettings(stored, prefs + mapOf("k2" to "", "new" to ""))
        assertEquals(listOf("k2", "new"), changes.map { it.key })
        assertEquals(listOf(2, 0), changes.map { it.id })
        assertTrue(changes.all { it.value.isEmpty() })
        assertEquals("old", stored[1].value)
    }

    @Test fun localAndHttpAnalysisPreserveVisionAndLocalOnlyBoundaries() {
        val image = "data:image/jpeg;base64,AA=="
        val vision = analysisParams("app", "OCR", false, image, true, true)
        assertEquals(image, vision.image)
        assertEquals("", vision.data)
        assertTrue(vision.manual)
        assertFalse(vision.localOnly)
        val text = analysisParams("app", "OCR", false, "sample", true, true)
        assertTrue(text.localOnly)
        assertEquals("sample", text.data)
        assertEquals("", text.image)
    }

    @Test fun deduplicatedPromptRetainsOrderAndTransactionDirection() {
        val labels = listOf(PromptCategory(BillType.Expend, " Lunch "), PromptCategory(BillType.Income, "Pay"),
            PromptCategory(BillType.Expend, "Lunch"), PromptCategory(BillType.Expend, "Tea"))
        assertEquals("Lunch,Tea", promptLabels(labels, BillType.Expend))
        assertEquals("Pay", promptLabels(labels, BillType.Income))
    }

    @Test fun monthIsHalfOpenIncludingLeapDay() {
        val (start, end) = monthBounds(2024, 2)
        assertEquals(monthBounds(2024, 3).first, end)
        val day = Calendar.getInstance().apply { timeInMillis = end - 1 }
        assertEquals(29, day.get(Calendar.DAY_OF_MONTH))
        assertTrue(start < end)
        assertEquals(0L to Long.MAX_VALUE, monthBounds(null, null))
    }

    @Test fun typedMerchantLearningKeepsStoreNumbersAndDifferentRulesSeparate() {
        assertEquals("店铺42", categoryMemoryKey("店铺42 ¥20.00"))
        assertEquals("Example", categoryMemoryKey("Example"))
        assertEquals("", categoryMemoryKey("12345"))
        fun key(type: String, item: String) = categoryRuleKey(
            """[{"type":"type","js":"$type"},{"type":"shopName","content":"Store"},{"type":"shopItem","content":"$item"},{"book":"default"}]"""
        )
        assertNotNull(key("Income", "Tea"))
        assertNotEquals(key("Income", "Tea"), key("Expend", "Tea"))
        assertNotEquals(key("Income", "Tea"), key("Income", ""))
        assertNull(categoryRuleKey("[]"))
    }

    @Test fun crossChannelCardAliasesRequireSupportingEvidence() {
        val first = BillInfoModel(id = 1, time = 5000, type = BillType.Expend, money = 10.0,
            accountNameFrom = "工行(1234)", shopName = "Tea  Shop", shopItem = "Tea", channel = "NOTICE")
        val second = first.copy(id = 2, time = 5500, channel = "OCR", shopName = "Tea Shop",
            accountNameFrom = "工商银行 1234")
        assertTrue(DuplicateDetector.isDuplicate(first, second))
        assertFalse(DuplicateDetector.isDuplicate(first, second.copy(accountNameFrom = "建行1234")))
        assertFalse(DuplicateDetector.isDuplicate(first, second.copy(accountNameFrom = "工商银行 4321")))
        assertFalse(DuplicateDetector.isDuplicate(first, second.copy(shopItem = "Cake")))
        assertNull(DuplicateDetector.selectParent(second, listOf(first, first.copy(id = 3, time = 5200))))
        assertEquals(3L, DuplicateDetector.selectParent(second,
            listOf(first, first.copy(id = 3, time = second.time)))?.id)
    }
}
