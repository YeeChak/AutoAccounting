package net.ankio.auto.service.ocr

/** Normalize whole leaf values; a space always separates consecutive values. */
internal class PageTextFingerprint {
    private val text = StringBuilder(LIMIT)
    private var nextCheck = LIMIT
    private var complete: String? = null
    val full get() = complete != null

    fun append(value: CharSequence?) {
        if (full || value.isNullOrBlank()) return
        if (text.isNotEmpty()) text.append(' ')
        text.append(value)
        if (text.length >= nextCheck) {
            val prefix = result()
            if (prefix.length == LIMIT) complete = prefix
            else nextCheck = text.length * 2
        }
    }

    fun result() = complete ?: text.toString().replace(thousands, "")
        .replace(numbers, "#").replace(whitespace, " ").trim().take(LIMIT)

    private companion object {
        const val LIMIT = 300
        val thousands = Regex("(?<=\\d),(?=\\d)")
        val numbers = Regex("\\d+(\\.\\d+)?")
        val whitespace = Regex("\\s+")
    }
}
