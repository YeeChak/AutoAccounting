package net.ankio.tap.columbus.sensors

import org.tensorflow.lite.Interpreter

/**
 * TensorFlow Lite 分类抽象；子类装载具体 .tflite 并实现 [predict]。
 * （原 columbus GestureSensor TfClassifier）
 */
open class TfClassifier {

    /** 默认空实现；由 [TapTfClassifier] 覆盖。 */
    open fun predict(input: ArrayList<Float>, size: Int): ArrayList<ArrayList<Float>> =
        ArrayList()

    // Each classifier belongs to a single sensor session. Keep exactly one input shape.
    private var buffers: TapBuffers? = null

    protected fun predict11(interpreter: Interpreter, input: ArrayList<Float>, size: Int) =
        infer(interpreter, input, size, flat = true)

    protected fun predict12(interpreter: Interpreter, input: ArrayList<Float>, size: Int) =
        infer(interpreter, input, size, flat = false)

    private fun infer(interpreter: Interpreter, input: ArrayList<Float>, size: Int, flat: Boolean):
        ArrayList<ArrayList<Float>> {
        val batch = buffers?.takeIf { it.width == input.size && it.size == size && it.flat == flat }
            ?: TapBuffers(input.size, size, flat).also { buffers = it }
        batch.prepare(input)
        interpreter.runForMultipleInputsOutputs(batch.inputs, batch.outputs)
        return arrayListOf(batch.output[0].toCollection(ArrayList(size)))
    }
}

/** Model 11 takes [width], model 12 takes [1, width, 1, 1]. Both return [1, size]. */
internal class TapBuffers(val width: Int, val size: Int, val flat: Boolean) {
    private val vector = if (flat) FloatArray(width) else null
    private val tensor = if (flat) null else Array(1) { Array(width) { Array(1) { FloatArray(1) } } }
    val inputs = arrayOf<Any>(vector ?: requireNotNull(tensor))
    val output = arrayOf(FloatArray(size))
    val outputs = hashMapOf<Int, Any>(0 to output)

    fun prepare(values: List<Float>) {
        require(values.size == width)
        if (vector != null) {
            for (i in values.indices) vector[i] = values[i]
        } else {
            val rows = requireNotNull(tensor)[0]
            for (i in values.indices) rows[i][0][0] = values[i]
        }
        output[0].fill(0f)
    }
}
