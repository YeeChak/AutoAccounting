package net.ankio.auto.ui.adapter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CategoryRulePreviewTest {
    @Test fun keepsConnectorOrderAndTreatsMarkupAsPlainText() {
        val preview = requireNotNull(CategoryRulePreview.parse(
            """[{"text":"🌿 <A>"},{"jsPre":" && ","text":"B"},{"jsPre":" || ","text":"C"},
                {"book":"日常","category":"文具","remark":"a\nb"}]"""
        ))
        assertEquals(listOf("🌿 <A>", "B", "C"), preview.conditions.map { it.text })
        assertEquals(
            listOf(null, CategoryRulePreview.Join.AND, CategoryRulePreview.Join.OR),
            preview.conditions.map { it.join }
        )
        assertEquals("日常", preview.book)
        assertEquals("文具", preview.category)
        assertEquals("a\nb", preview.remark)
    }

    @Test fun legacyResultsCanOmitRemarkAndContainExtraFields() {
        val preview = requireNotNull(CategoryRulePreview.parse(
            """[{"text":"A","js":"unused"},{"book":"Sample","id":1,"category":"Ticket"}]"""
        ))
        assertEquals("", preview.remark)
        assertEquals("A", preview.conditions.single().text)
        assertNull(preview.conditions.single().join)
    }

    @Test fun badDataDoesNotCrashTheWholeList() {
        for (invalid in listOf(
            "", "[", "null", "{}", "[]", "[null]", "[{}]",
            """[{"text":[]},{"book":"A","category":"B"}]""",
            """[{"book":"A","category":null}]"""
        )) {
            assertNull(CategoryRulePreview.parse(invalid))
        }
    }
}
