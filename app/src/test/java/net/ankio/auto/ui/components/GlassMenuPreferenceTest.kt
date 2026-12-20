package net.ankio.auto.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GlassMenuPreferenceTest {
    @Test
    fun displayOrderAndStoredValuesAreIndependent() {
        val choices = preferenceChoices(
            arrayOf("底部", "居中", "顶部"),
            arrayOf("bottom", "center", "top")
        )
        assertEquals(listOf("底部", "居中", "顶部"), choices?.keys?.toList())
        assertEquals("center", choices?.get("居中"))
    }

    @Test
    fun dynamicEntriesAndRepeatedTranslationsNeverLoseAnOption() {
        assertNull(preferenceChoices(null, null))
        assertNull(preferenceChoices(emptyArray(), emptyArray()))
        assertNull(preferenceChoices(arrayOf("A"), arrayOf("x", "y")))
        assertNull(preferenceChoices(arrayOf("相同", "相同"), arrayOf("x", "y")))
    }
}
