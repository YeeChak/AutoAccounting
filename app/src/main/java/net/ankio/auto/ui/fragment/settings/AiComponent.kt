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

import android.text.method.PasswordTransformationMethod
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
import org.ezbook.server.ai.AiFeature
import org.ezbook.server.ai.AiProfiles
import org.ezbook.server.ai.AiPreset
import org.ezbook.server.ai.AiProtocol
import org.ezbook.server.tools.runCatchingExceptCancel

/** The form is a draft until Save or a successful connection test. */
class AiComponent @JvmOverloads constructor(
    binding: ComponentAiBinding,
    private val feature: AiFeature = AiFeature.BOOKKEEPING
) : BaseComponent<ComponentAiBinding>(binding) {
    private var preset = AiPreset.CUSTOM
    private var format = AiProtocol.CHAT
    private var rendering = false
    private var credentialOrigin: String? = null
    private var following = false
    private var independent = false
    private var saving = false
    private val loading by lazy { LoadingUtils(context) }

    private fun title(item: AiPreset) = context.platformTitle(item)

    override fun onComponentCreate() {
        super.onComponentCreate()
        binding.platformCard.clipToOutline = true
        val stored = PrefManager.aiProfile(feature)
        independent = stored.isNotEmpty()
        following = feature.profileKey != null && !independent
        val separate = runCatching { AiProfiles.decode(stored) }.getOrNull()
        val connection = if (independent) separate else bookkeepingConnection()
        val existing = if (!independent && connection == null &&
            (PrefManager.apiUri.isNotBlank() || PrefManager.apiModel.isNotBlank() || PrefManager.apiKey.isNotBlank())
        ) {
            AiEndpoint(AiProtocol.find(PrefManager.apiProvider) ?: AiProtocol.CHAT,
                PrefManager.apiUri, PrefManager.apiModel)
        } else null
        val endpoint = connection?.endpoint ?: existing
        showPreset(endpoint?.preset ?: AiPreset.QWEN, endpoint)
        binding.etAiToken.setText(connection?.apiKey.orEmpty())
        credentialOrigin = aiOrigin(address())
        binding.aiModes.isVisible = feature.profileKey != null
        binding.aiModes.check(if (following) R.id.aiFollow else R.id.aiSeparate)
        bindListeners()
        displayMode()
        if (independent && separate == null) {
            showTestResult(false, context.getString(R.string.ai_invalid_profile))
        }
    }

    private fun displayMode() = with(binding) {
        val linked = if (following) bookkeepingConnection()?.endpoint else null
        aiLinkDetails.isVisible = linked != null
        if (linked != null) {
            aiLinkProtocol.text = linked.protocol.id
            // Show the server only. A path or query may contain a private credential.
            aiLinkServer.text = linked.baseUrl.toHttpUrlOrNull()?.let { url ->
                url.newBuilder().encodedPath("/").query(null).build().toString().trimEnd('/')
            }
            aiLinkUsage.setText(feature.usageId)
        }
        aiFormatHeading.isVisible = !following
        aiConnectionHeading.isVisible = !following
        aiFields.isVisible = !following
        aiProtocols.isVisible = !following && preset != AiPreset.GEMINI && preset != AiPreset.ANTHROPIC
        platformCard.isClickable = !following
        platformCard.isFocusable = !following
        aiProviderCaption.setText(if (following) R.string.ai_linked_platform else R.string.ai_provider_hint)
        actAiProvider.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0,
            if (following) 0 else R.drawable.aa_down, 0)
        actAiProvider.text = if (following) linked?.let { title(it.preset) }
            ?: context.getString(R.string.ai_no_connection) else title(preset)
        aiModelSummary.text = if (following) linked?.model.orEmpty()
            else actAiModel.text.toString().ifBlank { format.id }
        aiScopeHint.isVisible = true
        aiScopeHint.text = when {
            feature == AiFeature.BOOKKEEPING -> context.getString(R.string.ai_primary_hint)
            following && linked == null -> context.getString(
                if (independent) R.string.ai_follow_empty_reset else R.string.ai_follow_missing
            )
            following -> context.getString(if (independent) R.string.ai_follow_reset else R.string.ai_follow_explanation)
            else -> context.getString(R.string.ai_only_this_feature, context.getString(feature.titleId))
        }
        btnTestAi.isVisible = !following
        btnSaveAi.setText(if (following) R.string.ai_follow_button else R.string.btn_save)
        aiActions.isVisible = !following || independent
        tvTestResultContent.isVisible = false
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
        aiModes.setOnCheckedChangeListener { _, id ->
            following = id == R.id.aiFollow
            if (following) {
                root.findFocus()?.clearFocus()
                etAiToken.transformationMethod = PasswordTransformationMethod.getInstance()
            }
            displayMode()
        }
        val providers = AiPreset.entries.associateBy(::title)
        platformCard.setOnClickListener {
            if (following) return@setOnClickListener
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
                        credentialOrigin = null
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
                val origin = aiOrigin(address())
                if (credentialOrigin != null && origin != null && credentialOrigin != origin) {
                    etAiToken.setText("")
                }
                actAiModel.setSimpleItems(emptyArray())
                showFormat()
            }
        }
        etAiToken.doAfterTextChanged {
            credentialOrigin = if (it.isNullOrBlank()) null else aiOrigin(address())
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

    private fun submit(showLoading: Boolean, block: suspend () -> Unit) {
        if (saving) return
        saving = true
        val controls = with(binding) {
            listOf(aiFollow, aiSeparate, platformCard, aiChat, aiResponses, aiMessages, actAiModel,
                etAiBaseUrl, etAiToken, btnRefreshModels, btnSaveAi, btnTestAi)
        }
        controls.forEach { it.isEnabled = false }
        launch {
            try {
                if (showLoading) loading.show()
                block()
            } finally {
                saving = false
                if (showLoading) loading.close()
                if (uiReady()) controls.forEach { it.isEnabled = true }
            }
        }
    }

    private fun save(test: Boolean) = with(binding) {
        if (following) {
            if (!independent || test) return@with
            submit(showLoading = false) {
                runCatchingExceptCancel { PrefManager.followBookkeepingAi(feature) }
                    .onSuccess {
                        independent = false
                        val linked = bookkeepingConnection()
                        showPreset(linked?.endpoint?.preset ?: AiPreset.QWEN, linked?.endpoint)
                        etAiToken.setText(linked?.apiKey.orEmpty())
                        displayMode()
                        ToastUtils.info(R.string.ai_follow_saved)
                    }
                    .onFailure { ToastUtils.error(R.string.ai_save_failed) }
            }
            return@with
        }
        val endpoint = readEndpoint(requireModel = true) ?: return@with
        val token = etAiToken.text.toString().trim()
        submit(showLoading = test) {
            if (test) {
                val result = AiAPI.request(
                    "Reply briefly.", "Reply with OK.", endpoint.protocol.id, token, endpoint.baseUrl, endpoint.model
                )
                if (result.isFailure) {
                    showTestResult(false, context.getString(R.string.ai_test_failed_message,
                        result.exceptionOrNull()?.message.orEmpty()))
                    return@submit
                }
            }
            runCatchingExceptCancel { PrefManager.saveAi(endpoint, token, feature) }
                .onSuccess {
                    independent = feature.profileKey != null
                    credentialOrigin = aiOrigin(endpoint.baseUrl)
                    showPreset(endpoint.preset, endpoint)
                    displayMode()
                    if (test) showTestResult(true, context.getString(R.string.ai_test_success_message))
                    else ToastUtils.info(R.string.ai_saved)
                }
                .onFailure { ToastUtils.error(R.string.ai_save_failed) }
        }
    }

    private fun fetchModels() = with(binding) {
        val endpoint = readEndpoint(requireModel = false) ?: return@with
        val token = etAiToken.text.toString().trim()
        submit(showLoading = true) {
            val models = AiAPI.getModels(endpoint.protocol.id, token, endpoint.baseUrl)
            if (models.isEmpty()) ToastUtils.info(R.string.ai_models_manual)
            else {
                actAiModel.setSimpleItems(models.toTypedArray())
                actAiModel.post { if (uiReady() && !following) actAiModel.showDropDown() }
            }
        }
    }
}

/** Never carry a copied credential to a different scheme, host or port. */
internal fun aiOrigin(address: String): String? = address.toHttpUrlOrNull()?.run {
    "$scheme://$host:$port"
}

