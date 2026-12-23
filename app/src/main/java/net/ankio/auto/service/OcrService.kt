package net.ankio.auto.service

import android.content.Context
import android.view.ContextThemeWrapper
import android.view.accessibility.AccessibilityNodeInfo
import net.ankio.auto.adapter.ezbookkeeping.EzBookkeepingAdapter
import net.ankio.auto.adapter.ezbookkeeping.YuEBaoScan
import net.ankio.auto.ui.fragment.components.EzBalanceDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Base64
import androidx.lifecycle.lifecycleScope
import com.google.android.accessibility.selecttospeak.SelectToSpeakService
import com.google.android.accessibility.selecttospeak.SelectToSpeakService.TileTarget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import net.ankio.auto.R
import net.ankio.auto.constant.WorkMode
import net.ankio.auto.http.api.JsAPI
import net.ankio.auto.service.ocr.ocrFrame
import net.ankio.auto.service.ocr.frameStillValid
import net.ankio.auto.service.ocr.recognizeFrame
import net.ankio.auto.service.ocr.useVisionFirst
import net.ankio.auto.service.api.ICoreService
import net.ankio.auto.service.api.IService
import net.ankio.auto.service.ocr.OcrTools
import net.ankio.auto.service.ocr.TileRecoveryTicket
import net.ankio.auto.service.ocr.OcrViews
import net.ankio.auto.service.ocr.PageSignature
import net.ankio.auto.service.ocr.PageSignatureManager
import net.ankio.auto.service.overlay.SaveProgressView
import net.ankio.auto.storage.Logger
import net.ankio.auto.ui.dialog.RememberPageDialog
import net.ankio.auto.ui.utils.DisplayUtils
import net.ankio.auto.utils.PrefManager
import net.ankio.ocr.OcrProcessor
import org.ezbook.server.Server
import org.ezbook.server.constant.DataType
import org.ezbook.server.constant.LogLevel
import org.ezbook.server.intent.IntentType
import org.ezbook.server.models.BillResultModel
import org.ezbook.server.models.ResultModel
import org.ezbook.server.tools.runCatchingExceptCancel
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket

internal enum class OcrPulse(val durationMs: Long, val amplitude: Int) {
    LIGHT(30L, 64),
    STANDARD(300L, VibrationEffect.DEFAULT_AMPLITUDE),
}

internal class OcrTrigger(
    val rememberedPackage: String?, manualRequest: Boolean, val fromTile: Boolean,
    clickedAt: Long = 0L,
) {
    val manual = rememberedPackage == null && manualRequest
    val tileTime = if (manual && fromTile) clickedAt else 0L

    fun pulse(tileVibration: Boolean): OcrPulse? = when {
        !fromTile -> OcrPulse.STANDARD
        tileVibration -> OcrPulse.LIGHT
        else -> null
    }
}

/**
 * OCR 服务：截取屏幕并完成 OCR / AI 分析。
 *
 * **双击背部触发**由独立子服务 [BackTapOcrTriggerService] 负责，通过 OCR Intent 与本服务协作。
 */
class OcrService : ICoreService() {

    private var yieldDialog: EzBalanceDialog? = null
    private val ocrProcessor = OcrProcessor()
    private val modelMutex = Mutex()
    private var releaseModel: Job? = null
    private var destroyed = false
    private var saveProgressView: SaveProgressView? = null

    private val ocrView = OcrViews()

    /**
     * 服务创建时的初始化
     * 检查必要权限并初始化相关组件
     */
    override fun onCreate(coreService: CoreService) {
        super.onCreate(coreService)

        ocrProcessor.debug(PrefManager.debugMode)
            .log { string, type -> Logger.log(LogLevel.fromAndroidLevel(type), string) }

        serverStarted = true
        Logger.i("OCR service initialized")

        if (WorkMode.isOcrOrLSPatch()) {
            saveProgressView = SaveProgressView()
            saveProgressView?.show(this)
        }


    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) {

        if (intent?.getStringExtra("intentType") == IntentType.OCR.name) {
            coreService.lifecycleScope.launch {
                val trigger = OcrTrigger(
                    rememberedPackage = intent.getStringExtra(EXTRA_REMEMBERED_PAGE),
                    manualRequest = intent.getBooleanExtra("manual", false),
                    fromTile = intent.getBooleanExtra(EXTRA_FROM_TILE, false),
                    clickedAt = intent.getLongExtra(EXTRA_TILE_TIME, 0L),
                )
                val repair = trigger.manual && trigger.fromTile && recoveryTicket.consume(
                    intent.getStringExtra(EXTRA_TILE_RECOVERY), SystemClock.uptimeMillis()
                )
                triggerOcr(trigger, repair)
            }
        }

    }

    /**
     * 服务销毁时的清理工作
     */
    override fun onDestroy() {
        yieldDialog?.dismiss()
        yieldDialog = null
        // 与 triggerOcr 同在主线程。推理期间由其 finally 释放，避免关闭正在使用的 native 引擎。
        destroyed = true
        releaseModel?.cancel()
        if (!ocrDoing && modelMutex.tryLock()) {
            try { ocrProcessor.close() } finally { modelMutex.unlock() }
        }
        // 确保状态横幅被清理
        ocrView.dismiss()

        saveProgressView?.destroy()

    }

    /* -------------------------------- 业务逻辑 ------------------------------- */

    private var ocrDoing = false

    /**
     * 触发振动反馈
     * 在OCR识别开始时提供触觉反馈
     */
    private fun triggerVibration(pulse: OcrPulse) {
        try {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                // Android 12+ 使用VibratorManager
                val vibratorManager =
                    coreService.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vibratorManager.defaultVibrator
            } else {
                // Android 12以下使用传统Vibrator
                @Suppress("DEPRECATION")
                coreService.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }

            if (!vibrator.hasVibrator()) {
                Logger.w("Device does not support vibration")
                return
            }

            val vibrationEffect =
                VibrationEffect.createOneShot(pulse.durationMs, pulse.amplitude)
            vibrator.vibrate(vibrationEffect)
        } catch (e: Exception) {
            Logger.e("Vibration failed", e)
        }
    }

    /**
     * 触发OCR识别
     * 支持多种触发方式：双击背部、Intent、磁贴等
     * 所有异常和状态通过顶部横幅展示。
     */
    private suspend fun triggerOcr(trigger: OcrTrigger, repair: Boolean) {
        val manual = trigger.manual
        val rememberedPackage = trigger.rememberedPackage
        if (destroyed || ocrDoing) {
            Logger.d("[TapBack→OCR] skip: pipeline busy (ocrDoing=true) manual=$manual")
            return
        }

        val keyguardManager =
            coreService.getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager
        if (keyguardManager.isKeyguardLocked) {
            Logger.d("[TapBack→OCR] skip: keyguard locked manual=$manual")
            return
        }

        if (PrefManager.landscapeDnd && DisplayUtils.isWindowLandscape(coreService)) {
            Logger.d("[TapBack→OCR] skip: landscape DND enabled manual=$manual")
            return
        }

        ocrDoing = true
        var startedCapture = false
        try {
            if (!OcrTools.requestPermission(coreService, repair)) {
                Logger.d("[TapBack→OCR] skip: accessibility not ready manual=$manual")
                if (manual) ocrView.showError(
                    coreService,
                    coreService.getString(
                        if (OcrTools.hasPermission()) R.string.ocr_accessibility_disconnected
                        else R.string.ocr_error_accessibility_not_ready
                    )
                )
                return
            }

            val early = OcrTools.collapseStatusBar(trigger.tileTime)
            // Even after the full delay the cached package can refer to a closed payment page.
            val target = early ?: if (trigger.fromTile) OcrTools.awaitVisibleTileWindow() else null
            if (trigger.fromTile && target == null) {
                if (manual && !keyguardManager.isKeyguardLocked) {
                    val error = if (OcrTools.isServiceConnected()) R.string.ocr_error_no_foreground_app
                        else R.string.ocr_error_accessibility_not_ready
                    ocrView.showError(coreService, coreService.getString(error))
                }
                return
            }
            val topPackage = target?.pkg ?: OcrTools.getTopApp() ?: run {
                Logger.d("[TapBack→OCR] skip: no foreground package manual=$manual")
                if (manual) {
                    val message = if (OcrTools.isServiceConnected()) R.string.ocr_error_no_foreground_app
                    else R.string.ocr_error_accessibility_not_ready
                    ocrView.showError(coreService, coreService.getString(message))
                }
                return
            }

            // 在主线程从同一棵窗口树采集，异步识别结束后不再读取前台状态。
            if (keyguardManager.isKeyguardLocked) return
            var summary: YuEBaoScan? = null
            val page = SelectToSpeakService.instance?.capturePage(target?.id) { root ->
                if (manual && PrefManager.bookApp == EzBookkeepingAdapter.PKG &&
                    root.packageName?.toString() == "com.eg.android.AlipayGphone"
                ) summary = runCatching { readSavingsSummary(root) }.getOrNull()
            }
            if (target != null && page?.packageName != target.pkg) {
                ocrView.showError(coreService, coreService.getString(R.string.ocr_error_no_foreground_app))
                return
            }
            val packageName = page?.packageName ?: topPackage
            if (rememberedPackage != null) {
                // 收起通知栏后页面可能已切换，只有仍匹配的页面可以跳过应用白名单。
                if (page == null || page.packageName != rememberedPackage ||
                    !PrefManager.ocrAccessibilityAutoTrigger || !PageSignatureManager.matches(page)
                ) return
            } else if (!manual && packageName !in PrefManager.appWhiteList) {
                Logger.d("[TapBack→OCR] skip: package not in whitelist pkg=$packageName")
                return
            }

            startedCapture = true
            trigger.pulse(PrefManager.ocrTileVibration)?.let(::triggerVibration)
            Logger.i("[TapBack→OCR] proceed: pkg=$packageName manual=$manual")
            executeOcrFlow(packageName, manual, page, target, trigger.tileTime, early != null, summary)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Logger.e("OCR flow error", error)
            ocrView.dismiss()
        } finally {
            ocrDoing = false
            if (destroyed && modelMutex.tryLock()) {
                try { ocrProcessor.close() } finally { modelMutex.unlock() }
            }
            if (startedCapture && !PrefManager.ocrAccessibilityKeepAlive) {
                SelectToSpeakService.instance?.disableSelf()
            }
        }
    }

    /**
     * 执行OCR识别的完整流程
     *
     * 关键顺序：先截图（屏幕干净），再弹横幅告知用户进度。
     * 所有错误和结果均通过横幅展示，不使用 Toast。
     * @param manual 是否手动触发，手动且识别成功时弹窗询问是否记住此页面
     */
    private suspend fun executeOcrFlow(
        packageName: String, manual: Boolean, page: PageSignature?, target: TileTarget?, clickedAt: Long,
        overlap: Boolean, summary: YuEBaoScan?,
    ) {
        val startTime = SystemClock.uptimeMillis()
        val result = withContext(Dispatchers.IO) {
            performOcrCapture(packageName, manual, target, summary)
        } ?: return

        val totalTime = SystemClock.uptimeMillis() - startTime
        Logger.d("OCR completed in ${totalTime}ms")

        // 4. 在横幅上显示最终结果（展示服务端返回的具体信息）
        val billData = result.data
        if (billData != null) {
            val moneyText = String.format("¥%.2f", billData.billInfoModel.money)

            ocrView.showSuccess(coreService, moneyText) {
                if (manual && page != null && PrefManager.ocrAccessibilityAutoTrigger) {
                    showRememberPageDialog(page)
                }
            }
        } else {
            ocrView.showError(coreService, result.msg)
        }
        if (clickedAt > 0 && startTime - clickedAt in 0L..15_000L) {
            Logger.d("OCR tile readyMs=${startTime - clickedAt} totalMs=${SystemClock.uptimeMillis() - clickedAt} overlap=$overlap")
        }
    }

    /**
     * 展示记住页面弹窗
     * 若已有匹配规则则不再弹窗。Service 环境下 BaseSheetDialog 自动使用悬浮窗模式
     */
    private fun showRememberPageDialog(page: PageSignature) {
        if (!page.isValid() || PageSignatureManager.matches(page)) return
        coreService.lifecycleScope.launch {
            RememberPageDialog.show(coreService, page)
        }
    }

    /** 截图和预处理在 IO 线程完成，只有视觉识别需要编码图片。 */
    private suspend fun performOcrCapture(
        packageName: String, manual: Boolean, target: TileTarget?, summary: YuEBaoScan?,
    ): ResultModel<BillResultModel>? {
        val useVision = useVisionFirst(
            PrefManager.featureAiAvailable, PrefManager.aiVisionRecognition, manual, PrefManager.aiBillRecognition
        )
        val start = System.nanoTime()
        val source = runCatchingExceptCancel { OcrTools.takeScreenshot() }
            .onFailure { Logger.e("Screenshot failed", it) }.getOrNull()
            ?: return captureError(R.string.ocr_error_capture_failed)

        val bitmap = try {
            val valid = withContext(Dispatchers.Main) {
                // Never send an early frame to OCR or vision if the window changed during capture.
                val locked = coreService.getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked
                val stable = frameStillValid(locked, target) {
                    SelectToSpeakService.instance?.tileTarget(requireFullScreen = false)
                }
                if (!stable) return@withContext false
                ocrView.show(coreService, coreService.getString(R.string.ocr_status_processing_screenshot))
                true
            }
            if (!valid) {
                source.recycle()
                return captureError(R.string.ocr_error_capture_failed)
            }
            val frame = ocrFrame(source.width, source.height, DisplayUtils.getStatusBarHeight(coreService))
            val matrix = Matrix().apply {
                setScale(frame.width.toFloat() / source.width, frame.height.toFloat() / frame.sourceHeight)
            }
            Bitmap.createBitmap(source, 0, frame.top, source.width, frame.sourceHeight, matrix, true)
        } catch (error: Throwable) {
            source.recycle()
            throw error
        }
        if (source !== bitmap) source.recycle()

        try {
            Logger.d("Screenshot ready: ${bitmap.width}x${bitmap.height} in ${(System.nanoTime() - start) / 1_000_000}ms")
            // Check Alipay account summaries locally before ordinary bill recognition.
            val checkSavings = manual && packageName == "com.eg.android.AlipayGphone" &&
                PrefManager.bookApp == EzBookkeepingAdapter.PKG
            val localText = if (checkSavings) recognizeText(bitmap, quiet = useVision) else null
            val savings = summary?.takeIf { localText?.contains("余额宝") == true }
                ?: localText?.let { YuEBaoScan.parse(it) }
            if (savings != null) {
                withContext(Dispatchers.Main) {
                    ocrView.dismiss()
                    if (!destroyed) {
                        yieldDialog?.dismiss()
                        val themed = ContextThemeWrapper(coreService, R.style.AppTheme)
                        yieldDialog = EzBalanceDialog(themed, savings) {}
                        yieldDialog?.show()
                    }
                }
                return null
            }
            if (checkSavings && localText == null && !useVision) return null
            return recognizeFrame(
                vision = useVision,
                sendImage = {
                    withContext(Dispatchers.Main) {
                        ocrView.updateStatus(coreService.getString(R.string.ocr_status_ai_analyzing))
                    }
                    send2JsEngine("data:image/jpeg;base64,${bitmapToBase64(bitmap)}", packageName, manual)
                },
                recognizeText = { localOnly ->
                    val text = localText ?: recognizeText(bitmap) ?: return@recognizeFrame null
                    if (!AnalysisUtils.inWhitelist(text)) {
                        return@recognizeFrame captureError(R.string.ocr_error_keyword_filtered)
                    }
                    if (!localOnly) withContext(Dispatchers.Main) {
                        ocrView.updateStatus(coreService.getString(R.string.ocr_status_ai_analyzing))
                    }
                    send2JsEngine(text, packageName, manual, localOnly)
                }
            )
        } finally {
            bitmap.recycle()
        }
    }

    // Alipay draws the labels in columns, but exposes each amount with its own
    // label. Use only visible summary nodes from the same pre-capture window.
    private fun readSavingsSummary(root: AccessibilityNodeInfo): YuEBaoScan? {
        val labels = mutableSetOf<String>()
        var remaining = 180
        fun visit(node: AccessibilityNodeInfo, depth: Int) {
            if (depth > 40 || remaining-- <= 0 || node.isPassword) return
            if (node.isVisibleToUser) {
                val label = node.contentDescription?.toString().orEmpty()
                if (label.startsWith("昨日收益") || label.startsWith("总金额")) labels.add(label)
                if ("余额宝" in label || node.text?.contains("余额宝") == true) labels.add("余额宝")
            }
            if (labels.size >= 3 || remaining <= 0) return
            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: continue
                try {
                    visit(child, depth + 1)
                } finally {
                    child.recycle()
                }
                if (labels.size >= 3 || remaining <= 0) break
            }
        }
        visit(root, 0)
        return YuEBaoScan.parse(labels.joinToString(" "))
    }

    private suspend fun recognizeText(bitmap: Bitmap, quiet: Boolean = false): String? {
        withContext(Dispatchers.Main) {
            ocrView.show(coreService, coreService.getString(R.string.ocr_status_recognizing))
        }
        val text = runCatchingExceptCancel {
            releaseModel?.cancel()
            modelMutex.withLock {
                try {
                    ocrProcessor.attach(coreService).startProcess(bitmap)
                } finally {
                    // One cancellable timer per local recognition burst. Vision-only runs never load the engine.
                    releaseModel = coreService.lifecycleScope.launch(Dispatchers.Default) {
                        delay(120_000L)
                        modelMutex.withLock { ocrProcessor.release() }
                    }
                }
            }
        }.getOrElse {
            Logger.e("OCR recognition failed", it)
            return if (quiet) null else captureError(R.string.ocr_error_ocr_failed)
        }
        return text.ifBlank { if (quiet) null else captureError(R.string.ocr_error_empty_result) }
    }

    private suspend fun captureError(message: Int): Nothing? {
        withContext(Dispatchers.Main) {
            ocrView.showError(coreService, coreService.getString(message))
        }
        return null
    }

    /**
     * 将 Bitmap 压缩为 JPEG 并编码为 Base64
     * @param bitmap 位图（不回收，调用方负责）
     * @return Base64 字符串
     */
    private fun bitmapToBase64(bitmap: Bitmap): String {
        val stream = object : java.io.ByteArrayOutputStream(64 * 1024) {
            fun encoded() = Base64.encodeToString(buf, 0, count, Base64.NO_WRAP)
        }
        check(bitmap.compress(Bitmap.CompressFormat.JPEG, 60, stream))
        return stream.encoded()
    }

    /**
     * 将识别结果交给 JS 引擎做规则/AI 识别。
     * 开启视觉识别时传 image，body 为 data:image/xxx;base64,xxx，服务端据此识别为图片。
     */
    private suspend fun send2JsEngine(
        text: String,
        app: String,
        manual: Boolean,
        localOnly: Boolean = false
    ): ResultModel<BillResultModel> {
        Logger.d("app=$app, length=${text.length}, manual=$manual, localOnly=$localOnly")
        if (Server.activeAnalysis == null && WorkMode.isOcrOrLSPatch() && !waitForLocalServer()) {
            return ResultModel(503, coreService.getString(R.string.server_error_connection_message), null)
        }
        val result = JsAPI.analysis(
            DataType.OCR,
            text,
            app,
            fromAppData = false,
            manual = manual,
            localOnly = localOnly,
        )

        if (result.data != null) {
            Logger.d("Bill recognized")
        } else {
            Logger.w("Analysis failed(${result.code}): ${result.msg}")
        }
        return result
    }

    private suspend fun waitForLocalServer(): Boolean = withTimeoutOrNull(4_000L) {
        val address = InetSocketAddress("127.0.0.1", Server.PORT)
        var ready = false
        while (!ready) {
            ready = try {
                Socket().use { it.connect(address, 200) }
                true
            } catch (_: IOException) {
                delay(100)
                false
            }
        }
        ready
    } ?: false

    companion object : IService {
        const val EXTRA_REMEMBERED_PAGE = "rememberedPagePackage"
        internal const val EXTRA_FROM_TILE = "ocrFromQuickSettingsTile"
        internal const val EXTRA_TILE_TIME = "ocrTileUptime"
        internal const val EXTRA_TILE_RECOVERY = "ocrTileRecovery"
        internal val recoveryTicket = TileRecoveryTicket()

        /** 服务启动状态 */
        var serverStarted = false

        /**
         * 检查是否有使用情况访问权限
         */
        override fun hasPermission(): Boolean {
            return OcrTools.hasPermission()
        }

        /**
         * 启动权限设置页面
         */
        override fun startPermissionActivity(context: Context) {

        }


    }
}



