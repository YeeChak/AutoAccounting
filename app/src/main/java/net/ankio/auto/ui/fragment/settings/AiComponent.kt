/*
 * Copyright (C) 2025 ankio

 * Licensed under the Apache License, Version 3.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-3.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package net.ankio.auto.ui.fragment.settings

import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import net.ankio.auto.R
import net.ankio.auto.ui.utils.ListPopupUtilsGeneric
import net.ankio.auto.databinding.ComponentAiBinding
import net.ankio.auto.http.api.AiAPI
import net.ankio.auto.ui.api.BaseComponent
import androidx.core.content.ContextCompat
import net.ankio.auto.ui.utils.LoadingUtils
import net.ankio.auto.ui.utils.ToastUtils
import net.ankio.auto.utils.CustomTabsHelper
import net.ankio.auto.utils.PrefManager
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.ezbook.server.ai.AiEndpoint
import org.ezbook.server.ai.AiPreset
import org.ezbook.server.ai.AiProtocol
import org.ezbook.server.tools.runCatchingExceptCancel

/** The form is a draft until Save or a successful connection test. */
class AiComponent(binding: ComponentAiBinding) : BaseComponent<ComponentAiBinding>(binding) {
    private var preset = AiPreset.CUSTOM
    private var format = AiProtocol.CHAT
    private var rendering = false
    private var savedHost: String? = null

    private fun title(item: AiPreset): String = when (item) {
        AiPreset.QWEN -> context.getString(R.string.ai_preset_qwen)
        AiPreset.BAILIAN -> context.getString(R.string.ai_preset_bailian)
        AiPreset.CUSTOM -> context.getString(R.string.ai_preset_custom)
        AiPreset.OPENAI -> "OpenAI"
        AiPreset.ANTHROPIC -> "Anthropic"
        AiPreset.DEEPSEEK -> "DeepSeek"
        AiPreset.GEMINI -> "Google Gemini"
    }

    override fun onComponentCreate() {
        super.onComponentCreate()
        binding.platformCard.clipToOutline = true
        val fresh = PrefManager.apiKey.isBlank() && PrefManager.apiUri.isBlank() && PrefManager.apiModel.isBlank()
        val saved = if (fresh) null else runCatching {
            AiEndpoint.resolve(PrefManager.apiProvider, PrefManager.apiUri, PrefManager.apiModel)
        }.getOrNull()
        val initial = when {
            fresh -> AiPreset.QWEN
            saved != null -> saved.preset
            else -> AiPreset.CUSTOM
        }
        showPreset(initial, saved ?: if (fresh) null else AiEndpoint(
            AiProtocol.find(PrefManager.apiProvider) ?: AiProtocol.CHAT, PrefManager.apiUri, PrefManager.apiModel
        ))
        binding.etAiToken.setText(PrefManager.apiKey)
        savedHost = address().toHttpUrlOrNull()?.host
        bindListeners()
    }

    private fun showPreset(item: AiPreset, current: AiEndpoint? = null) = with(binding) {
        rendering = true
        preset = item
        format = current?.protocol ?: item.protocol
        actAiProvider.text = title(item)
        btnGetToken.isVisible = item.keyPage.isNotEmpty()
        etAiBaseUrl.setText(current?.baseUrl ?: item.base)
        actAiModel.setText(current?.model ?: item.model, false)
        actAiModel.setSimpleItems(listOfNotNull(item.model.takeIf { it.isNotBlank() }).toTypedArray())
        aiChat.isVisible = item.supports(AiProtocol.CHAT)
        aiResponses.isVisible = item.supports(AiProtocol.RESPONSES)
        aiMessages.isVisible = item.supports(AiProtocol.MESSAGES)
        aiProtocols.isVisible = item !in listOf(AiPreset.GEMINI, AiPreset.ANTHROPIC)
        when (format) {
            AiProtocol.CHAT -> aiProtocols.check(R.id.aiChat)
            AiProtocol.RESPONSES -> aiProtocols.check(R.id.aiResponses)
            AiProtocol.MESSAGES -> aiProtocols.check(R.id.aiMessages)
            AiProtocol.GEMINI -> Unit
        }
        showFormat()
        rendering = false
    }

    private fun showFormat() = with(binding) {
        aiProtocolLabel.text = format.id
        aiModelSummary.text = actAiModel.text.toString().ifBlank { format.id }
        tilAiBaseUrl.helperText = if (address().contains("{WorkspaceId}"))
            context.getString(R.string.ai_bailian_workspace) else null
        tilAiToken.error = null
        tilAiBaseUrl.error = null
        tilAiModel.error = null
        tvTestResultContent.isVisible = false
    }

    private fun address() = binding.etAiBaseUrl.text?.toString()?.trim().orEmpty()

    private fun bindListeners() = with(binding) {
        val providers = AiPreset.entries.associateBy(::title)
        platformCard.setOnClickListener {
            ListPopupUtilsGeneric.create<AiPreset>(context)
                .setAnchor(actAiProvider)
                .setList(providers)
                .setSelectedValue(preset)
                .setOnItemClick { _, _, selected ->
                    if (preset == selected) return@setOnItemClick
                    if (selected == AiPreset.CUSTOM && format != AiProtocol.GEMINI) {
                        showPreset(selected, AiEndpoint(format, address(), actAiModel.text.toString()))
                    } else {
                        etAiToken.setText("")
                        savedHost = null
                        showPreset(selected)
                    }
                }.show()
        }
        aiProtocols.setOnCheckedChangeListener { _, id ->
            if (rendering) return@setOnCheckedChangeListener
            val next = when (id) {
                R.id.aiResponses -> AiProtocol.RESPONSES
                R.id.aiMessages -> AiProtocol.MESSAGES
                else -> AiProtocol.CHAT
            }
            val base = address()
            val updated = runCatching { AiEndpoint.resolve(format.id, base, "") }
                .getOrNull()?.switchTo(next)?.baseUrl
            if (updated != null && updated != base) etAiBaseUrl.setText(updated)
            else if (base.contains("{WorkspaceId}")) {
                etAiBaseUrl.setText(if (next == AiProtocol.MESSAGES)
                    preset.base.replace("/compatible-mode/", "/apps/anthropic/") else preset.base)
            }
            format = next
            showFormat()
        }
        etAiBaseUrl.doAfterTextChanged {
            if (!rendering) {
                val host = address().toHttpUrlOrNull()?.host
                if (savedHost != null && host != null && savedHost != host) {
                    etAiToken.setText("")
                    savedHost = null
                }
                actAiModel.setSimpleItems(emptyArray())
                showFormat()
            }
        }
        etAiToken.doAfterTextChanged {
            tilAiToken.error = null
            tvTestResultContent.isVisible = false
        }
        actAiModel.doAfterTextChanged {
            aiModelSummary.text = it.toString().ifBlank { format.id }
            tilAiModel.error = null
            tvTestResultContent.isVisible = false
        }
        btnGetToken.setOnClickListener { CustomTabsHelper.launchUrlOrCopy(preset.keyPage) }
        btnRefreshModels.setOnClickListener { fetchModels() }
        btnTestAi.setOnClickListener { save(test = true) }
        btnSaveAi.setOnClickListener { save(test = false) }
    }

    private fun readEndpoint(requireModel: Boolean): AiEndpoint? = with(binding) {
        val endpoint = runCatching {
            AiEndpoint.resolve(format.id, address(), actAiModel.text.toString())
        }.getOrNull()
        if (endpoint == null || address().isEmpty()) {
            tilAiBaseUrl.error = context.getString(if (address().contains("{WorkspaceId}"))
                R.string.ai_bailian_workspace else R.string.ai_invalid_url)
            return null
        }
        if (etAiToken.text.isNullOrBlank()) {
            tilAiToken.error = context.getString(R.string.error_token_required)
            return null
        }
        if (requireModel && actAiModel.text.isNullOrBlank()) {
            tilAiModel.error = context.getString(R.string.ai_test_no_config)
            return null
        }
        endpoint
    }

    private fun showTestResult(success: Boolean, message: String) = with(binding) {
        tvTestResultContent.isVisible = true
        tvTestResultContent.setTextColor(ContextCompat.getColor(context,
            if (success) R.color.aa_good else R.color.aa_rose))
        tvTestResultContent.text = message
    }

    private fun save(test: Boolean) = with(binding) {
        val endpoint = readEndpoint(requireModel = true) ?: return@with
        val token = etAiToken.text.toString().trim()
        val loading = LoadingUtils(context)
        launch {
            try {
                if (test) {
                    loading.show()
                    val result = AiAPI.request(
                        "Reply briefly.", "Reply with OK.", endpoint.protocol.id, token, endpoint.baseUrl, endpoint.model
                    )
                    if (result.isFailure) {
                        showTestResult(false, context.getString(R.string.ai_test_failed_message,
                            result.exceptionOrNull()?.message.orEmpty()))
                        return@launch
                    }
                }
                runCatchingExceptCancel { PrefManager.saveAi(endpoint, token) }
                    .onSuccess {
                        savedHost = endpoint.baseUrl.toHttpUrlOrNull()?.host
                        showPreset(endpoint.preset, endpoint)
                        if (test) showTestResult(true, context.getString(R.string.ai_test_success_message))
                        else ToastUtils.info(R.string.ai_saved)
                    }
                    .onFailure { ToastUtils.error(R.string.ai_save_failed) }
            } finally {
                if (test) loading.close()
            }
        }
    }

    private fun fetchModels() = with(binding) {
        val endpoint = readEndpoint(requireModel = false) ?: return@with
        val token = etAiToken.text.toString().trim()
        val loading = LoadingUtils(context)
        launch {
            try {
                loading.show()
                val models = AiAPI.getModels(endpoint.protocol.id, token, endpoint.baseUrl)
                if (models.isEmpty()) ToastUtils.info(R.string.ai_models_manual)
                else {
                    actAiModel.setSimpleItems(models.toTypedArray())
                    actAiModel.showDropDown()
                }
            } finally {
                loading.close()
            }
        }
    }
}

