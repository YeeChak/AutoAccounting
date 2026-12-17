package net.ankio.auto.service.ocr

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.provider.Settings
import android.view.Display
import com.google.android.accessibility.selecttospeak.SelectToSpeakService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import net.ankio.auto.App
import net.ankio.auto.BuildConfig
import net.ankio.auto.R
import net.ankio.auto.storage.Logger
import net.ankio.auto.utils.SystemUtils
import net.ankio.shell.Shell
import java.io.File
import java.io.FileOutputStream
import kotlin.coroutines.resume

/**
 * OCR 助手：负责截图与前台应用检测
 */
object OcrTools {

    private val SERVICE_CLASS = SelectToSpeakService::class.java
    private val COMPONENT_NAME = "${BuildConfig.APPLICATION_ID}/${SERVICE_CLASS.name}"

    // ======================== 核心功能 ========================

    /**
     * 当前前台应用包名（供 OCR 规则引擎 app 参数）。
     */
    suspend fun getTopApp(): String? {
        val service = SelectToSpeakService.instance ?: waitForServiceConnected(2_000L)
        return service?.getTopPackage()
    }

    /** 截取当前屏幕 */
    suspend fun takeScreenshot(outFile: File): Boolean = withContext(Dispatchers.IO) {
        val service = SelectToSpeakService.instance ?: return@withContext false

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return@withContext false

        suspendCancellableCoroutine { cont ->
            service.takeScreenshot(
                Display.DEFAULT_DISPLAY,
                service.mainExecutor,
                object : AccessibilityService.TakeScreenshotCallback {
                    override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                        val bitmap =
                            Bitmap.wrapHardwareBuffer(result.hardwareBuffer, result.colorSpace)
                        val success = bitmap?.let {
                            val saved = saveBitmap(it, outFile)
                            it.recycle()
                            saved
                        } ?: false
                        result.hardwareBuffer.close()
                        cont.resume(success)
                    }

                    override fun onFailure(errorCode: Int) {
                        Logger.e("Screenshot failed: $errorCode")
                        cont.resume(false)
                    }
                })
        }
    }

    private fun saveBitmap(bitmap: Bitmap, file: File): Boolean = try {
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        true
    } catch (e: Exception) {
        false
    }

    // ======================== 权限管理 ========================

    fun hasPermission() = SystemUtils.isAccessibilityServiceEnabled(SERVICE_CLASS)


    fun isServiceConnected(): Boolean = SelectToSpeakService.instance != null

    suspend fun waitForServiceConnected(timeoutMs: Long = 2_500L): SelectToSpeakService? {
        return SelectToSpeakService.instance ?: withTimeoutOrNull(timeoutMs) {
            var service = SelectToSpeakService.instance
            while (service == null) {
                delay(100)
                service = SelectToSpeakService.instance
            }
            service
        }
    }

    /** 等待系统自动绑定，必要时通过 Root 或 Shizuku 重新绑定。 */
    suspend fun requestPermission(): Boolean {
        if (hasPermission()) {
            if (isServiceConnected() || waitForServiceConnected() != null) return true
        }

        val attemptedRebind = try {
            withContext(Dispatchers.IO) {
                Shell(BuildConfig.APPLICATION_ID).use { shell ->
                    if (isServiceConnected() || !(shell.rootPermission() || shell.shizukuPermission())) {
                        false
                    } else {
                        tryEnableViaShell(shell, forceRestart = hasPermission() && !isServiceConnected())
                        true
                    }
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Logger.w("Could not rebind OCR accessibility service", error)
            false
        }
        if (attemptedRebind && waitForServiceConnected(3_000L) != null) return true
        if (isServiceConnected()) return true

        withContext(Dispatchers.Main) { openSettings() }
        return false
    }

    private suspend fun tryEnableViaShell(shell: Shell, forceRestart: Boolean) {
        val cmdGet = "settings get secure enabled_accessibility_services"
        val current = shell.exec(cmdGet).trim()
        val alreadyEnabled = COMPONENT_NAME in current.split(':')
        if (alreadyEnabled && forceRestart && !isServiceConnected()) {
            // Complete both writes even if the OCR request is cancelled during the rebind.
            withContext(NonCancellable) {
                try {
                    writeEnabledServices(shell, removeAccessibilityComponent(current, COMPONENT_NAME))
                    delay(250)
                } finally {
                    val latest = shell.exec(cmdGet).trim()
                    writeEnabledServices(shell, appendAccessibilityComponent(latest, COMPONENT_NAME))
                    shell.exec("settings put secure accessibility_enabled 1")
                }
            }
        } else if (!alreadyEnabled) {
            writeEnabledServices(shell, appendAccessibilityComponent(current, COMPONENT_NAME))
            shell.exec("settings put secure accessibility_enabled 1")
        } else if (!isServiceConnected()) {
            shell.exec("settings put secure accessibility_enabled 1")
        }
    }

    private suspend fun writeEnabledServices(shell: Shell, value: String) {
        val quoted = value.replace("'", "'\\''")
        shell.exec("settings put secure enabled_accessibility_services '$quoted'")
    }

    private fun openSettings() {
        SystemUtils.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    }

    suspend fun collapseStatusBar() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            SelectToSpeakService.instance?.performGlobalAction(
                AccessibilityService.GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE
            )
        } else {
            withContext(Dispatchers.IO) {
                Shell(BuildConfig.APPLICATION_ID).use { shell ->
                    runCatching {
                        if (shell.checkPermission()) {
                            shell.exec("cmd statusbar collapse")
                        }
                    }
                }
            }
        }
        delay(500)
    }
}

internal fun removeAccessibilityComponent(current: String, component: String): String =
    accessibilityComponents(current).filterNot { it == component }.joinToString(":")

internal fun appendAccessibilityComponent(current: String, component: String): String =
    (accessibilityComponents(current).filterNot { it == component } + component).joinToString(":")

private fun accessibilityComponents(current: String): List<String> =
    current.trim().takeUnless { it == "null" }.orEmpty().split(':').filter { it.isNotEmpty() }
