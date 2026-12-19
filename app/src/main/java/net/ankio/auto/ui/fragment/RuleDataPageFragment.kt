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
import net.ankio.auto.utils.PackageManagerCompat
import org.ezbook.server.db.model.RuleModel

/**
 * 数据规则页面Fragment
 *
 * 该Fragment是RuleManageFragment的子页面，负责展示和管理数据规则，包括：
 * - 左侧应用列表展示
 * - 规则筛选（规则类型、创建者）
 * - 搜索功能
 * - 规则管理功能
 *
 * @author ankio
 */
class RuleDataPageFragment : BasePageFragment<RuleModel, FragmentRuleDataPageBinding>() {
    override val loadOnCreate = false
    private var railJob: Job? = null

    /** 当前选中的应用包名 */
    var app: String = ""

    /** 数据类型筛选（NOTICE/DATA） */
    var type: String = ""

    /** 创建者筛选（USER/OFFICIAL） */
    var creator = ""

    /** 搜索关键词 */
    var searchData = ""

    /**
     * 应用信息数据类 - 统一的数据结构，消除双重维护
     * 按照Linus的"好品味"原则：一个数据结构解决一个问题
     */
    data class AppInfo(
        val packageName: String,
        val name: String,
        val lastUpdate: Long,
        val icon: android.graphics.drawable.Drawable
    )

    /** 应用列表 - 单一数据源，消除索引转换的特殊情况 */
    private var appList = emptyList<AppInfo>()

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
        setUpLeftData()
        setupFilterButtons()
        setUpSearch()
        setupSearchToggle()
        refreshLeftData()
    }

    /**
     * 设置左侧应用列表数据
     * 消除索引转换 - 直接使用数组索引，无特殊情况
     */
    private fun setUpLeftData() {
        binding.leftList.setOnItemSelectedListener { menuItem ->
            page = 1
            // Linus式简化：无需索引转换，直接使用数组位置
            val index = menuItem.id - 1
            if (index in appList.indices) {
                app = appList[index].packageName
                Logger.d("Selected app: $app (${appList[index].name})")
                reload()
            } else {
                Logger.w("Invalid app selection index: $index, list size: ${appList.size}")
            }
        }
    }

    override fun onReturnToView() {
        if (railJob?.isActive != true) refreshLeftData()
    }

    private fun refreshLeftData() {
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
                        AppInfo(name, pm.getApplicationLabel(info).toString(), pkg.lastUpdateTime, thumbnail)
                    }
                }
                // Returning to the tab should keep the selected app and avoid rebuilding
                // the rail or clearing the visible rules while checking for changes.
                if (apps.isNotEmpty() && apps == appList) {
                    reloadSilently()
                    return@launch
                }
                val selected = apps.indexOfFirst { it.packageName == app }.coerceAtLeast(0)
                binding.leftList.clear()
                appList = apps
                apps.forEachIndexed { index, info ->
                    binding.leftList.addMenuItem(RailMenuItem(index + 1, info.icon, info.name))
                }
                if (!binding.leftList.selectItem(selected)) {
                    app = ""
                    statusPage.showEmpty()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logger.e("Error refreshing left data", e)
                statusPage.showError()
            }
        }
    }

    override fun onDestroyView() {
        appList = emptyList()
        super.onDestroyView()
    }

    /**
     * 设置过滤按钮：类型、创建者
     */
    private fun setupFilterButtons() {
        setupTypeButton()
        setupCreatorButton()
    }

    /**
     * 配置“类型”筛选按钮：全部/通知/数据/OCR
     */
    private fun setupTypeButton() {
        val labels = resources.getStringArray(R.array.rule_type_options)
        binding.typeButton.text = labels[0]

        val items = linkedMapOf(
            labels[0] to "",
            labels[1] to "NOTICE",
            labels[2] to "DATA",
            labels[3] to "OCR"
        )

        // 统一风格：点击主按钮弹出菜单
        binding.typeButton.setOnClickListener { anchorView ->
            net.ankio.auto.ui.utils.ListPopupUtilsGeneric.create<String>(requireContext())
                .setAnchor(anchorView)
                .setList(items)
                .setOnItemClick { _, key, value ->
                    type = value
                    binding.typeButton.text = key
                    Logger.d("Rule type filter updated: type='$type'")
                    reload()
                }
                .show()
        }
    }

    /**
     * 配置“创建者”筛选按钮：全部/用户/系统
     */
    private fun setupCreatorButton() {
        val labels = resources.getStringArray(R.array.creator_options)
        binding.creatorButton.text = labels[0]

        val items = linkedMapOf(
            labels[0] to "",
            labels[1] to "user",
            labels[2] to "system"
        )

        // 统一风格：点击主按钮弹出菜单
        binding.creatorButton.setOnClickListener { anchorView ->
            net.ankio.auto.ui.utils.ListPopupUtilsGeneric.create<String>(requireContext())
                .setAnchor(anchorView)
                .setList(items)
                .setOnItemClick { _, key, value ->
                    creator = value
                    binding.creatorButton.text = key
                    Logger.d("Creator filter updated: creator='$creator'")
                    reload()
                }
                .show()
        }
    }

    /**
     * 设置搜索功能 - 简化的文本监听器
     */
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
        // 搜索按钮：切换到搜索框
        binding.searchButton.setOnClickListener {
            binding.filterSearchContainer.displayedChild = 1
            binding.searchEditText.requestFocus()
        }

        // 返回按钮：切换回过滤行
        binding.searchBackButton.setOnClickListener {
            binding.filterSearchContainer.displayedChild = 0
            // 清空搜索内容并重新加载
            if (searchData.isNotEmpty()) {
                binding.searchEditText.setText("")
            }
        }
    }
}
