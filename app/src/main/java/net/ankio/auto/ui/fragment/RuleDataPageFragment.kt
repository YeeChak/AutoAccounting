/*
 * Copyright (C) 2025 ankio(ankio@ankio.net)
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

import android.os.Bundle
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.addCallback
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import android.view.View
import android.text.Editable
import android.text.TextWatcher
import androidx.core.graphics.drawable.toBitmap
import androidx.core.graphics.drawable.toDrawable
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import net.ankio.auto.utils.CoroutineUtils.withIO
import kotlinx.coroutines.launch
import net.ankio.auto.R
import net.ankio.auto.databinding.FragmentRuleDataPageBinding
import net.ankio.auto.http.api.RuleManageAPI
import net.ankio.auto.storage.Logger
import net.ankio.auto.ui.adapter.DataRuleAdapter
import net.ankio.auto.ui.api.BasePageFragment
import net.ankio.auto.ui.components.WrapContentLinearLayoutManager
import net.ankio.auto.ui.models.RailMenuItem
import net.ankio.auto.ui.utils.ListPopupUtilsGeneric
import net.ankio.auto.utils.PackageManagerCompat
import org.ezbook.server.db.model.RuleModel

/**
 * 数据规则页面Fragment
 *
 * 该Fragment是RuleManageFragment的子页面，负责展示和管理数据规则，包括：
 * - 横向应用列表展示
 * - 规则筛选（规则类型、创建者）
 * - 搜索功能
 * - 规则管理功能
 *
 * @author ankio
 */
class RuleDataPageFragment : BasePageFragment<RuleModel, FragmentRuleDataPageBinding>() {
    override val loadOnCreate = false
    private var railJob: Job? = null
    private var searchBack: OnBackPressedCallback? = null

    /** 当前选中的应用包名 */
    var app: String = ""

    /** 数据类型筛选（NOTICE/DATA） */
    var type: String = ""

    /** 创建者筛选（USER/OFFICIAL） */
    var creator = ""

    /** 搜索关键词 */
    var searchData = ""

    private var appList = emptyList<RailMenuItem>()

    /**
     * 加载数据的主要方法
     * 根据当前筛选条件从API获取规则数据列表
     *
     * @return 规则数据模型列表
     */
    override suspend fun loadData(): List<RuleModel> =
        RuleManageAPI.list(app, type, creator, page, pageSize, searchData)

    /**
     * 创建数据适配器
     * 配置RecyclerView的布局管理器和适配器
     *
     * @return 配置好的DataRuleAdapter实例
     */
    override fun onCreateAdapter(): RecyclerView.Adapter<*> {
        binding.statusPage.fillViewport()
        val recyclerView = binding.statusPage.contentView!!
        recyclerView.layoutManager = WrapContentLinearLayoutManager(requireContext())
        return DataRuleAdapter(this)
    }

    /**
     * Fragment视图创建完成后的初始化
     * 设置左侧数据、下拉框过滤器和搜索功能
     */
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setupFilterButtons()
        setUpSearch()
        setupSearchToggle()
        refreshApps()
    }

    override fun onReturnToView() {
        if (railJob?.isActive != true) refreshApps()
    }

    private fun refreshApps() {
        railJob = viewLifecycleOwner.lifecycleScope.launch {
            try {
                val pm = requireContext().packageManager
                val res = resources
                val size = res.getDimensionPixelSize(R.dimen.rule_app_icon_size)
                val previous = appList.associateBy { it.packageName }
                val apps = withIO {
                    RuleManageAPI.apps().keySet().mapNotNull { name ->
                        val pkg = PackageManagerCompat.getPackageInfo(pm, name) ?: return@mapNotNull null
                        val cached = previous[name]
                        if (cached != null && cached.lastUpdate == pkg.lastUpdateTime) return@mapNotNull cached
                        val info = pkg.applicationInfo ?: return@mapNotNull null
                        val icon = runCatching { pm.getApplicationIcon(info) }.getOrNull() ?: return@mapNotNull null
                        // Rasterize adaptive launcher icons at the actual display size, outside the draw pass.
                        val thumbnail = runCatching { icon.toBitmap(size, size).toDrawable(res) }.getOrDefault(icon)
                        RailMenuItem(name, pm.getApplicationLabel(info).toString(), pkg.lastUpdateTime, thumbnail)
                    }
                }
                // Returning to the tab should keep the selected app and avoid rebuilding
                // the rail or clearing the visible rules while checking for changes.
                if (apps.isNotEmpty() && apps == appList) {
                    reloadSilently()
                    return@launch
                }
                appList = apps
                binding.leftList.showApps(apps, app) { packageName ->
                    page = 1
                    app = packageName
                    reload()
                }
                if (apps.isEmpty()) {
                    app = ""
                    statusPage.showEmpty()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logger.e("Error refreshing rule apps", e)
                statusPage.showError()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        searchBack?.isEnabled = binding.filterSearchContainer.displayedChild == 1
    }

    override fun onPause() {
        searchBack?.isEnabled = false
        super.onPause()
    }

    override fun onDestroyView() {
        searchBack = null
        appList = emptyList()
        super.onDestroyView()
    }

    /**
     * 设置过滤按钮：类型、创建者
     */
    private fun setupFilterButtons() {
        fun filter(
            button: TextView, label: Int, description: Int,
            options: Int, values: List<String>, current: String, onChange: (String) -> Unit
        ) {
            val labels = resources.getStringArray(options)
            val items = labels.zip(values).toMap()
            var selected = current
            fun render() {
                val index = values.indexOf(selected).coerceAtLeast(0)
                button.text = if (index == 0) getString(label) else labels[index]
                button.isSelected = index != 0
                button.contentDescription = getString(R.string.rule_filter_value, getString(description), labels[index])
            }
            render()
            button.setOnClickListener { anchor ->
                ListPopupUtilsGeneric.create<String>(requireContext())
                    .setAnchor(anchor)
                    .setList(items)
                    .setSelectedValue(selected)
                    .setOnItemClick { _, _, value ->
                        if (value != selected) {
                            selected = value
                            onChange(value)
                            render()
                            reload()
                        }
                    }.show()
            }
        }
        filter(binding.typeButton, R.string.rule_kind, R.string.filter_rule_type,
            R.array.rule_type_options, listOf("", "NOTICE", "DATA", "OCR"), type) { type = it }
        filter(binding.creatorButton, R.string.rule_origin, R.string.filter_creator,
            R.array.creator_options, listOf("", "user", "system"), creator) { creator = it }
    }

    private fun setUpSearch() {
        binding.searchEditText.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun afterTextChanged(s: Editable?) {}

            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val query = s?.toString().orEmpty()
                if (query == searchData) return
                searchData = query
                if (appList.isNotEmpty()) searchChanged()
            }
        })
    }

    /**
     * 搜索切换：点击筛选行中的搜索按钮，切换到搜索框；点击返回按钮切换回过滤行
     */
    private fun setupSearchToggle() {
        val field = binding.searchEditText
        val ime = WindowInsetsControllerCompat(requireActivity().window, field)
        val back = requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, false) {
            binding.searchBackButton.performClick()
        }
        searchBack = back
        binding.searchButton.setOnClickListener {
            binding.filterSearchContainer.displayedChild = 1
            back.isEnabled = true
            field.requestFocus()
            ime.show(WindowInsetsCompat.Type.ime())
        }
        binding.searchBackButton.setOnClickListener {
            back.isEnabled = false
            ime.hide(WindowInsetsCompat.Type.ime())
            field.clearFocus()
            binding.filterSearchContainer.displayedChild = 0
            if (searchData.isNotEmpty()) field.setText("")
        }
        if (searchData.isNotEmpty()) {
            binding.filterSearchContainer.displayedChild = 1
            back.isEnabled = true
            field.setText(searchData)
        }
    }
}
