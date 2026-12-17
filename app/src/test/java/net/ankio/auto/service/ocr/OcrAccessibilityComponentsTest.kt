package net.ankio.auto.service.ocr

import org.junit.Assert.assertEquals
import org.junit.Test

class OcrAccessibilityComponentsTest {
    private val ocr = "net.ankio.auto/com.example.OcrService"
    private val first = "example.one/.Service"
    private val last = "example.two/.Service"

    @Test
    fun handlesEmptyAndUnsetLists() {
        for (current in listOf("", "null", "::")) {
            assertEquals("", removeAccessibilityComponent(current, ocr))
            assertEquals(ocr, appendAccessibilityComponent(current, ocr))
        }
    }

    @Test
    fun removesOnlyExactComponentNames() {
        assertEquals("", removeAccessibilityComponent(ocr, ocr))
        assertEquals("$first:$last", removeAccessibilityComponent("$first:$ocr:$last", ocr))
        assertEquals("$ocr.Other", removeAccessibilityComponent("$ocr.Other:$ocr", ocr))
    }

    @Test
    fun removesDuplicatesAndKeepsOtherComponentsInOrder() {
        assertEquals("$first:$last", removeAccessibilityComponent("$ocr:$first:$ocr:$last:$ocr", ocr))
        assertEquals("$first:$last:$ocr", appendAccessibilityComponent("$first:$ocr:$last:$ocr", ocr))
    }

    @Test
    fun keepsOneColonBetweenComponents() {
        val current = ":$first::$last:"
        val appended = appendAccessibilityComponent(current, ocr)
        assertEquals("$first:$last:$ocr", appended)
        assertEquals(appended, appendAccessibilityComponent(appended, ocr))
        assertEquals("$first:$last", removeAccessibilityComponent(appended, ocr))
    }
}
