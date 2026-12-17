package net.ankio.auto.adapter.ezbookkeeping

import android.text.InputType
import androidx.annotation.StringRes
import androidx.lifecycle.lifecycleScope
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import net.ankio.auto.R
import net.ankio.auto.ui.api.BaseSheetDialog
import net.ankio.auto.ui.dialog.EditorDialogBuilder
import net.ankio.auto.ui.utils.ToastUtils
import net.ankio.auto.utils.PrefManager

internal class EzBookkeepingPreferences(
    private val fragment: PreferenceFragmentCompat,
    private val onSync: () -> Unit,
) {
    fun bind() {
        click("ezBookkeepingUrl") {
            edit(R.string.ezb_server_url, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI,
                PrefManager.ezBookkeepingUrl) { value ->
                try {
                    val normalized = EzBookkeepingConfig.normalizeServerUrl(value)
                    if (normalized != PrefManager.ezBookkeepingUrl) {
                        PrefManager.ezBookkeepingUrl = normalized
                        resetDefaults()
                    }
                    if (EzBookkeepingConfig.isCleartextPublicHost(normalized)) ToastUtils.warn(R.string.ezb_cleartext)
                } catch (_: EzBookkeepingException.ConfigError) {
                    ToastUtils.error(R.string.ezb_invalid_url)
                }
            }
        }
        click("ezBookkeepingToken") {
            edit(R.string.ezb_api_token, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
                "", secret = true) { value ->
                val token = value.trim()
                if (token.any { it.code !in 33..126 }) {
                    ToastUtils.error(R.string.ezb_auth_error)
                } else if (token != PrefManager.ezBookkeepingToken) {
                    PrefManager.ezBookkeepingToken = token
                    resetDefaults()
                }
            }
        }
        click("ezBookkeepingTestConnection") {
            runOperation("ezBookkeepingTestConnection") {
                val profile = EzBookkeepingSyncManager.testConnection()
                fragment.getString(R.string.ezb_connected, profile.username, profile.defaultCurrency)
            }
        }
        click("ezBookkeepingSyncNow") {
            runOperation("ezBookkeepingSyncNow") {
                EzBookkeepingSyncManager.syncMetadata().message().also { onSync() }
            }
        }
        click("ezBookkeepingDefaultAccount") {
            val accounts = EzBookkeepingSyncManager.metadata()?.accounts.orEmpty()
            choose(R.string.ezb_default_account, R.string.ezb_clear, accounts.map { it.displayName to it.displayName },
                PrefManager.ezBookkeepingDefaultAccount) { PrefManager.ezBookkeepingDefaultAccount = it }
        }
        click("ezBookkeepingDefaultTransferCategory") {
            choose(R.string.ezb_default_transfer, R.string.ezb_auto, transferCategories(),
                PrefManager.ezBookkeepingDefaultTransferCategoryId) { PrefManager.ezBookkeepingDefaultTransferCategoryId = it }
        }
        refresh()
    }

    fun refresh() {
        val selected = PrefManager.bookApp == EzBookkeepingAdapter.PKG
        listOf(
            "ezBookkeepingCategory",
            "ezBookkeepingUrl",
            "ezBookkeepingToken",
            "ezBookkeepingTestConnection",
            "ezBookkeepingSyncNow",
            "ezBookkeepingDefaultAccount",
            "ezBookkeepingDefaultTransferCategory",
        ).forEach { pref(it)?.isVisible = selected }
        if (!selected) return
        val url = PrefManager.ezBookkeepingUrl
        val warn = url.isNotBlank() && runCatching { EzBookkeepingConfig.isCleartextPublicHost(url) }.getOrDefault(false)
        pref("ezBookkeepingUrl")?.summary = when {
            warn -> "$url\n${fragment.getString(R.string.ezb_cleartext)}"
            url.isBlank() -> fragment.getString(R.string.ezb_no_server)
            else -> url
        }
        pref("ezBookkeepingToken")?.summary = EzBookkeepingConfig.maskToken(PrefManager.ezBookkeepingToken)
            .ifBlank { fragment.getString(R.string.ezb_no_token) }
        pref("ezBookkeepingDefaultAccount")?.summary = PrefManager.ezBookkeepingDefaultAccount
            .ifBlank { fragment.getString(R.string.ezb_clear) }
        pref("ezBookkeepingDefaultTransferCategory")?.summary =
            transferCategories().firstOrNull { it.first == PrefManager.ezBookkeepingDefaultTransferCategoryId }?.second
                ?: fragment.getString(R.string.ezb_auto)
    }

    private fun resetDefaults() {
        PrefManager.ezBookkeepingDefaultAccount = ""
        PrefManager.ezBookkeepingDefaultTransferCategoryId = ""
    }

    private fun transferCategories(): List<Pair<String, String>> =
        EzBookkeepingSyncManager.metadata()?.categories.orEmpty().filter { it.type == CAT_TYPE_TRANSFER }
            .map { it.id to "${it.parentName} - ${it.name}" }

    private fun pref(key: String): Preference? = fragment.findPreference(key)

    private fun click(key: String, action: () -> Unit) {
        pref(key)?.setOnPreferenceClickListener { action(); true }
    }

    private fun edit(@StringRes title: Int, inputType: Int, initial: String, secret: Boolean = false, save: (String) -> Unit) {
        BaseSheetDialog.create<EditorDialogBuilder>(fragment.requireContext())
            .setStrictPassword(secret)
            .setInputType(inputType)
            .setTitleInt(title)
            .setMessage(initial)
            .setEditorPositiveButton(R.string.sure_msg) { save(it); refresh() }
            .setNegativeButton(R.string.cancel_msg, null)
            .show()
    }

    private fun choose(
        @StringRes title: Int, @StringRes empty: Int, options: List<Pair<String, String>>,
        current: String, save: (String) -> Unit,
    ) {
        val choices = listOf("" to fragment.getString(empty)) + options
        MaterialAlertDialogBuilder(fragment.requireContext())
            .setTitle(title)
            .setSingleChoiceItems(choices.map { it.second }.toTypedArray(),
                choices.indexOfFirst { it.first == current }) { dialog, index ->
                save(choices[index].first)
                refresh()
                dialog.dismiss()
            }
            .setNegativeButton(R.string.cancel_msg, null)
            .show()
    }

    private fun runOperation(key: String, operation: suspend () -> String) {
        val preference = pref(key) ?: return
        preference.isEnabled = false
        fragment.viewLifecycleOwner.lifecycleScope.launch {
            try {
                ToastUtils.info(operation())
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                ToastUtils.error(error.ezUserMessage())
            } finally {
                preference.isEnabled = true
                refresh()
            }
        }
    }
}
