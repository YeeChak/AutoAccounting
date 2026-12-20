package net.ankio.auto.service.ocr

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.view.Display
import com.google.android.accessibility.selecttospeak.SelectToSpeakService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import net.ankio.auto.BuildConfig
import net.ankio.auto.storage.Logger
import net.ankio.auto.utils.PrefManager
import net.ankio.auto.utils.SystemUtils
import net.ankio.shell.Shell
import kotlin.coroutines.resume

/**
 * OCR 助手：负责截图与前台应用检测
 */
object OcrTools {

    private val SERVICE_CLASS = SelectToSpeakService::class.java
    private val COMPONENT_NAME = "${BuildConfig.APPLICATION_ID}/${SERVICE_CLASS.name}"

    private val recovery = AccessibilityRecovery(COMPONENT_NAME)

    // ======================== 核心功能 ========================

    /**
     * 当前前台应用包名（供 OCR 规则引擎 app 参数）。
     */
    suspend fun getTopApp(): String? {
        val service = SelectToSpeakService.instance ?: waitForServiceConnected(2_000L)
        return service?.getTopPackage()
    }

    // 调用方在 IO 协程中直接接管软件位图。取消时由 continuation 释放未交付的结果。
    suspend fun takeScreenshot(): Bitmap? {
        val service = SelectToSpeakService.instance ?: return null
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null

        return suspendCancellableCoroutine { cont ->
            service.takeScreenshot(
                Display.DEFAULT_DISPLAY,
                Dispatchers.IO.asExecutor(),
                object : AccessibilityService.TakeScreenshotCallback {
                    override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                        val bitmap = try {
                            result.hardwareBuffer.use { buffer ->
                                if (!cont.isActive) return
                                val hardware = Bitmap.wrapHardwareBuffer(buffer, result.colorSpace)
                                try {
                                    hardware?.copy(Bitmap.Config.ARGB_8888, false)
                                } finally {
                                    hardware?.recycle()
                                }
                            }
                        } catch (error: Exception) {
                            Logger.e("Screenshot copy failed", error)
                            null
                        }
                        cont.resume(bitmap) { _, unused, _ -> unused?.recycle() }
                    }

                    override fun onFailure(errorCode: Int) {
                        Logger.e("Screenshot failed: $errorCode")
                        cont.resume(null)
                    }
                }
            )
        }
    }

    // ======================== 权限管理 ========================

    fun hasPermission() = SystemUtils.isAccessibilityServiceEnabled(SERVICE_CLASS)


    fun isServiceConnected(): Boolean = SelectToSpeakService.instance != null

    suspend fun waitForServiceConnected(timeoutMs: Long = 2_500L): SelectToSpeakService? {
        return SelectToSpeakService.instance ?: withTimeoutOrNull(timeoutMs) {
            SelectToSpeakService.awaitConnection()
        }
    }

    /** Give Android a chance to bind normally before attempting a one-off repair. */
    suspend fun requestPermission(context: Context, verifiedTile: Boolean): Boolean {
        val enabled = hasPermission()
        if (enabled && isServiceConnected()) return true
        val canRepair = enabled && verifiedTile && context.checkSelfPermission(
            Manifest.permission.WRITE_SECURE_SETTINGS
        ) == PackageManager.PERMISSION_GRANTED
        if (enabled && waitForServiceConnected(if (canRepair) 800L else 2_500L) != null) return true

        val attemptedRebind = try {
            withContext(Dispatchers.IO) {
                if (canRepair) {
                    val resolver = context.contentResolver
                    val setting = Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
                    return@withContext recovery.reconnect(
                        allowed = {
                            !isServiceConnected() &&
                                context.getSystemService(PowerManager::class.java).isInteractive &&
                                !context.getSystemService(KeyguardManager::class.java).isKeyguardLocked
                        },
                        read = { Settings.Secure.getString(resolver, setting) },
                        write = { Settings.Secure.putString(resolver, setting, it) },
                    )
                }
                // Never undo a user disabling an always-on service. Existing on-demand
                // Root/Shizuku installations can still enable it for a single screenshot.
                if (!hasPermission() && (enabled || PrefManager.ocrAccessibilityKeepAlive)) return@withContext false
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

    internal suspend fun awaitVisibleTileWindow(): SelectToSpeakService.TileTarget? =
        withTimeoutOrNull(4_000L) {
            var target = SelectToSpeakService.instance?.tileTarget(requireFullScreen = false)
            while (target == null) {
                delay(150L)
                target = SelectToSpeakService.instance?.tileTarget(requireFullScreen = false)
            }
            target
        }

    internal suspend fun collapseStatusBar(clickedAt: Long): SelectToSpeakService.TileTarget? {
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
        return awaitTileTarget(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) clickedAt else 0L,
            SystemClock::uptimeMillis,
        ) { SelectToSpeakService.instance?.tileTarget() }
    }
}

internal fun removeAccessibilityComponent(current: String, component: String): String =
    accessibilityComponents(current).filterNot { it == component }.joinToString(":")

internal fun appendAccessibilityComponent(current: String, component: String): String =
    (accessibilityComponents(current).filterNot { it == component } + component).joinToString(":")

private fun accessibilityComponents(current: String): List<String> =
    current.trim().takeUnless { it == "null" }.orEmpty().split(':').filter { it.isNotEmpty() }
