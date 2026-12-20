/*
 * Copyright (C) 2026 ankio(ankio@ankio.net)
 * Licensed under the Apache License, Version 3.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *         http://www.apache.org/licenses/LICENSE-3.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *   limitations under the License.
 */

package net.ankio.auto.ui.fragment

import android.content.res.ColorStateList
import android.os.Bundle
import android.view.View
import android.webkit.WebView
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.google.gson.Gson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import net.ankio.auto.R
import net.ankio.auto.databinding.FragmentSummaryWebviewBinding
import net.ankio.auto.http.api.BillAPI
import net.ankio.auto.storage.Logger
import net.ankio.auto.ui.api.BaseWebViewFragment
import net.ankio.auto.utils.CoroutineUtils.withIO
import net.ankio.auto.utils.PeriodSelector
import net.ankio.auto.utils.PeriodSelector.Period
import net.ankio.auto.utils.PeriodSelector.PeriodData
import net.ankio.auto.utils.PrefManager
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class SummaryWebViewFragment : BaseWebViewFragment<FragmentSummaryWebviewBinding>() {
    private val gson = Gson()
    private lateinit var range: PeriodData
    private var privateMode = false
    private var request: Job? = null

    override fun getWebView(): WebView = binding.webView

    override fun loadInitialUrl() = "file:///android_asset/summary/summary.html"

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        if (!::range.isInitialized) {
            val type = Period.entries.find { it.name == savedInstanceState?.getString("period") }
                ?: Period.THIS_MONTH
            privateMode = savedInstanceState?.getBoolean("private", PrefManager.homePrivacyMode)
                ?: PrefManager.homePrivacyMode
            range = if (type == Period.CUSTOM && savedInstanceState != null) {
                val start = savedInstanceState.getLong("start")
                val end = savedInstanceState.getLong("end")
                PeriodData(type, start, end, PeriodSelector.formatRangeLabel(start, end))
            } else {
                PeriodSelector.calculatePeriodData(requireContext(), type)
            }
        }
        super.onViewCreated(view, savedInstanceState)
        binding.topAppBar.apply {
            subtitle = rangeLabel()
            setNavigationOnClickListener { findNavController().popBackStack() }
            setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    R.id.action_filter_period -> {
                        val anchor = findViewById<View>(item.itemId) ?: this
                        PeriodSelector.showPeriod(context, anchor, range) { selected ->
                            if (!uiReady()) return@showPeriod
                            range = selected
                            if (isWebViewReady) {
                                binding.webView.evaluateJavascript("window.beginPeriod()", null)
                                loadSummary()
                            } else {
                                subtitle = rangeLabel()
                            }
                        }
                        true
                    }
                    R.id.action_privacy_mode -> {
                        privateMode = !privateMode
                        updatePrivacyIcon()
                        if (isWebViewReady) {
                            binding.webView.evaluateJavascript("window.togglePrivacyMode($privateMode)", null)
                        }
                        true
                    }
                    else -> false
                }
            }
        }
        updatePrivacyIcon()
        binding.swipeRefreshLayout.setOnRefreshListener {
            if (isWebViewReady) loadSummary() else binding.swipeRefreshLayout.isRefreshing = false
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        if (::range.isInitialized) {
            outState.putString("period", range.type.name)
            outState.putLong("start", range.startTime)
            outState.putLong("end", range.endTime)
            outState.putBoolean("private", privateMode)
        }
        super.onSaveInstanceState(outState)
    }

    private fun updatePrivacyIcon() {
        binding.topAppBar.menu.findItem(R.id.action_privacy_mode).apply {
            setIcon(if (privateMode) R.drawable.aa_hide else R.drawable.aa_show)
            iconTintList = ColorStateList.valueOf(requireContext().getColor(R.color.aa_ink))
            setTitle(if (privateMode) R.string.home_show_totals else R.string.home_hide_totals)
        }
    }

    private fun rangeLabel(): String {
        val zone = ZoneId.systemDefault()
        val start = Instant.ofEpochMilli(range.startTime).atZone(zone).toLocalDate()
        val end = Instant.ofEpochMilli(range.endTime).atZone(zone).toLocalDate()
        val withYear = start.year != end.year || start.year != LocalDate.now(zone).year
        val format = DateTimeFormatter.ofPattern(if (withYear) "yyyy.MM.dd" else "MM.dd")
        if (start == end) return start.format(format)
        val endFormat = if (start.year != end.year) format else DateTimeFormatter.ofPattern("MM.dd")
        return start.format(format) + " – " + end.format(endFormat)
    }

    override fun onWebViewReady() = loadSummary()

    private fun loadSummary() {
        request?.cancel()
        if (range.type != Period.CUSTOM) {
            range = PeriodSelector.calculatePeriodData(requireContext(), range.type)
        }
        binding.topAppBar.subtitle = rangeLabel()
        val period = range
        request = viewLifecycleOwner.lifecycleScope.launch {
            val json = try {
                withIO {
                    BillAPI.summary(period.startTime, period.endTime, period.displayName)
                        ?.let { gson.toJson(it) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logger.e("加载收支统计失败", e)
                null
            }
            if (!isActive || !uiReady() || !isWebViewReady) return@launch
            val script = if (json == null) "window.showError()" else "window.setJson($json, $privateMode)"
            binding.webView.evaluateJavascript(script, null)
            binding.swipeRefreshLayout.isRefreshing = false
        }
    }

    override fun onDestroyView() {
        request?.cancel()
        request = null
        super.onDestroyView()
    }
}
