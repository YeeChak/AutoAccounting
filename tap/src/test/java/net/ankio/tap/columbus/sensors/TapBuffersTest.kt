package net.ankio.tap.columbus.sensors

import org.junit.Assert.*
import org.junit.Test

class TapBuffersTest {
    @Test fun flatAndFourDimensionalBatchesOverwriteEveryFeatureWithoutReallocation() {
        for (flat in listOf(true, false)) {
            val batch = TapBuffers(300, 7, flat)
            val original = batch.inputs.single()
            val out = batch.outputs.getValue(0)
            repeat(20) { iteration ->
                val values = List(300) { it.toFloat() - 100 * iteration }
                batch.prepare(values)
                assertSame(original, batch.inputs.single())
                assertSame(out, batch.output)
                assertArrayEquals(FloatArray(7), batch.output.single(), 0f)
                batch.output.single().fill(42f)
                if (flat) {
                    assertArrayEquals(values.toFloatArray(), original as FloatArray, 0f)
                } else {
                    @Suppress("UNCHECKED_CAST")
                    val tensor = original as Array<Array<Array<FloatArray>>>
                    val row = tensor.single()
                    assertEquals(300, row.size)
                    for (i in values.indices) assertEquals(values[i], row[i].single().single(), 0f)
                }
            }
        }
    }
}
