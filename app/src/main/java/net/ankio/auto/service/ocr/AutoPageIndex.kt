package net.ankio.auto.service.ocr

/** Rebuild only when automatic recognition or the remembered pages change. */
internal class AutoPageIndex(enabled: Boolean, pages: List<PageSignature>) {
    private val byPackage = if (enabled) pages.filter { it.isValid() }.groupBy { it.packageName }
        else emptyMap()

    val active get() = byPackage.isNotEmpty()
    fun watches(pkg: String) = pkg in byPackage

    fun candidates(page: PageSignature) =
        byPackage[page.packageName].orEmpty().filter { it.activityName == page.activityName }
}
