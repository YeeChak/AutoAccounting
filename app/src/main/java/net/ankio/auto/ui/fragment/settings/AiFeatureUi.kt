package net.ankio.auto.ui.fragment.settings

import android.content.Context
import android.os.Bundle
import androidx.navigation.NavController
import net.ankio.auto.R
import net.ankio.auto.utils.PrefManager
import org.ezbook.server.ai.AiConnection
import org.ezbook.server.ai.AiEndpoint
import org.ezbook.server.ai.AiFeature
import org.ezbook.server.ai.AiPreset
import org.ezbook.server.ai.AiProfiles

internal const val AI_FEATURE_ARG = "ai_feature"

internal fun NavController.configureAi(feature: AiFeature) {
    navigate(R.id.aiConfigFragment, Bundle(1).apply { putString(AI_FEATURE_ARG, feature.name) })
}

internal val AiFeature.titleId get() = when (this) {
    AiFeature.BOOKKEEPING -> R.string.setting_ai_config
    AiFeature.ANALYSIS -> R.string.ai_feature_analysis
    AiFeature.VISION -> R.string.ai_feature_vision
    AiFeature.CATEGORY -> R.string.setting_ai_category_recognition
    AiFeature.ASSET -> R.string.setting_ai_asset_mapping
    AiFeature.RULE -> R.string.ai_feature_rules
}

internal val AiFeature.usageId get() = when (this) {
    AiFeature.BOOKKEEPING -> R.string.ai_primary_hint
    AiFeature.ANALYSIS -> R.string.ai_usage_analysis
    AiFeature.VISION -> R.string.ai_usage_vision
    AiFeature.CATEGORY -> R.string.ai_usage_category
    AiFeature.ASSET -> R.string.ai_usage_asset
    AiFeature.RULE -> R.string.ai_usage_rule
}

internal fun Context.platformTitle(item: AiPreset): String = when (item) {
    AiPreset.QWEN -> getString(R.string.ai_preset_qwen)
    AiPreset.BAILIAN -> getString(R.string.ai_preset_bailian)
    AiPreset.CUSTOM -> getString(R.string.ai_preset_custom)
    AiPreset.OPENAI -> "OpenAI"
    AiPreset.ANTHROPIC -> "Anthropic"
    AiPreset.DEEPSEEK -> "DeepSeek"
    AiPreset.GEMINI -> "Google Gemini"
}

internal fun bookkeepingConnection(): AiConnection? {
    val key = PrefManager.apiKey
    if (key.isBlank()) return null
    return runCatching {
        val endpoint = AiEndpoint.resolve(PrefManager.apiProvider, PrefManager.apiUri, PrefManager.apiModel)
        AiConnection(endpoint, key)
    }.getOrNull()
}

/** Display names never contain a URL, credential or raw stored profile. */
internal fun Context.aiModelDescription(
    feature: AiFeature,
    stored: String = PrefManager.aiProfile(feature),
    bookkeeping: AiEndpoint? = bookkeepingConnection()?.endpoint
): String {
    val custom = try {
        AiProfiles.decode(stored)
    } catch (_: IllegalArgumentException) {
        return getString(R.string.ai_invalid_profile)
    }
    val endpoint = custom?.endpoint ?: bookkeeping
    val model = endpoint?.model?.takeIf { it.isNotBlank() }
    return when {
        model == null -> getString(R.string.ai_no_connection)
        custom == null && feature != AiFeature.BOOKKEEPING -> getString(R.string.ai_linked_model, model)
        else -> platformTitle(endpoint.preset) + " · " + model
    }
}
