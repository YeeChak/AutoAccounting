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
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import net.ankio.auto.R
import net.ankio.auto.databinding.FragmentAssetBinding
import net.ankio.auto.http.api.AssetsAPI
import net.ankio.auto.ui.adapter.AssetSelectorAdapter
import net.ankio.auto.ui.api.BaseFragment
import net.ankio.auto.ui.api.BaseSheetDialog
import net.ankio.auto.ui.dialog.BottomSheetDialogBuilder
import net.ankio.auto.ui.utils.MenuSymbol
import net.ankio.auto.ui.theme.TileTone
import net.ankio.auto.ui.utils.ListPopupUtilsGeneric
import net.ankio.auto.ui.utils.ToastUtils
import org.ezbook.server.constant.AssetsType
import org.ezbook.server.db.model.AssetsModel

/**
 * 资产管理Fragment
 *
 * 类别显示在账户名下方，所有类别共用本地置顶和拖动顺序。
 */
class AssetFragment : BaseFragment<FragmentAssetBinding>() {

    /** 资产适配器 */
    private lateinit var adapter: AssetSelectorAdapter
    private var accounts: List<AssetsModel>? = null

    /** 类型筛选：null 表示全部，非空则只显示指定类型 */
    private var selectedTypes: Set<AssetsType>? = null

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setupViews()
        setupTypeFilter()
        setupRecyclerView()
        loadData()
    }

    override fun onReturnToView() = loadData()

    /**
     * 设置UI组件
     */
    private fun setupViews() {
        // 返回按钮
        binding.topAppBar.setNavigationOnClickListener {
            findNavController().popBackStack()
        }

        // 添加按钮
        binding.addButton.setOnClickListener {
            navigateToAssetEdit(0L)
        }

        // 下拉刷新
        binding.statusPage.swipeRefreshLayout?.setOnRefreshListener {
            loadData()
            binding.statusPage.swipeRefreshLayout?.isRefreshing = false
        }
    }

    /**
     * 设置类型筛选
     * 单选：全部/普通/信用/借出方/债权人
     */
    private fun setupTypeFilter() {
        val chipToTypes = mapOf(
            R.id.chip_all to null as Set<AssetsType>?,
            R.id.chip_normal to setOf(AssetsType.NORMAL),
            R.id.chip_credit to setOf(AssetsType.CREDIT),
            R.id.chip_borrower to setOf(AssetsType.BORROWER),
            R.id.chip_creditor to setOf(AssetsType.CREDITOR)
        )
        binding.typeFilters.check(chipToTypes.entries.first { it.value == selectedTypes }.key)
        binding.typeFilters.setOnCheckedChangeListener { _, chipId ->
            selectedTypes = chipToTypes[chipId]
            val loaded = accounts
            if (loaded.isNullOrEmpty()) {
                if (!binding.statusPage.isLoading()) loadData()
                return@setOnCheckedChangeListener
            }
            adapter.filterAccounts(loaded, selectedTypes)
            showResults()
            binding.statusPage.contentView?.scrollToPosition(0)
        }
    }

    /**
     * 设置RecyclerView
     */
    private fun setupRecyclerView() {
        val recyclerView = binding.statusPage.contentView!!
        recyclerView.layoutManager = LinearLayoutManager(requireContext())
        recyclerView.itemAnimator = null

        adapter = AssetSelectorAdapter(showCategory = true)
            .setOnItemClickListener { asset, _ ->
                navigateToAssetEdit(asset.id)
            }
            .setOnItemLongClickListener { asset, view ->
                showAssetActionMenu(asset, view)
            }
            .setOnDeleteClickListener { asset ->
                // 滑动删除触发
                showDeleteConfirmDialog(asset)
            }

        recyclerView.adapter = adapter

        adapter.enableOrdering(recyclerView)
    }

    /**
     * 加载资产数据
     * 根据 selectedTypes 筛选：null 显示全部，非空则只显示指定类型
     */
    private fun loadData() {
        accounts = null
        binding.statusPage.showLoading()

        launch {
            try {
                val loaded = AssetsAPI.list()
                adapter.showAccounts(loaded, selectedTypes)
                accounts = loaded
                showResults()
            } catch (e: Exception) {
                binding.statusPage.showError()
            }
        }
    }

    private fun showResults() {
        if (adapter.size() == 0) binding.statusPage.showEmpty() else binding.statusPage.showContent()
    }

    /**
     * 跳转到资产编辑页面
     */
    private fun navigateToAssetEdit(assetId: Long) {
        val bundle = Bundle().apply {
            putLong("assetId", assetId)
        }
        findNavController().navigate(R.id.assetEditFragment, bundle)
    }

    /**
     * 显示资产操作菜单（编辑/删除）
     */
    private fun showAssetActionMenu(asset: AssetsModel, anchorView: View) {
        val pinLabel = if (adapter.isPinned(asset)) R.string.asset_unpin else R.string.asset_pin
        val actionMap = linkedMapOf(
            getString(pinLabel) to "pin",
            getString(R.string.edit) to "edit",
            getString(R.string.delete) to "delete"
        )

        ListPopupUtilsGeneric.create<String>(requireContext())
            .setAnchor(anchorView)
            .setList(actionMap)
            .setSymbol {
                when (it) {
                    "pin" -> MenuSymbol(R.drawable.aa_pin, TileTone.Violet)
                    "edit" -> MenuSymbol(R.drawable.aa_edit)
                    else -> MenuSymbol(R.drawable.aa_trash, TileTone.Rose, destructive = true)
                }
            }
            .setOnItemClick { _, _, value ->
                when (value) {
                    "pin" -> adapter.togglePin(asset, binding.statusPage.contentView!!)
                    "edit" -> navigateToAssetEdit(asset.id)
                    "delete" -> showDeleteConfirmDialog(asset)
                }
            }
            .toggle()
    }

    /**
     * 显示删除确认对话框
     */
    private fun showDeleteConfirmDialog(asset: AssetsModel) {
        BaseSheetDialog.create<BottomSheetDialogBuilder>(requireContext())
            .setTitle(getString(R.string.delete_asset))
            .setMessage(getString(R.string.delete_asset_message, asset.name))
            .setPositiveButton(getString(R.string.ok)) { _, _ ->
                launch {
                    AssetsAPI.delete(asset.id)
                    ToastUtils.info(getString(R.string.delete_asset_success))
                    // 刷新列表
                    loadData()
                }
            }
            .setNegativeButton(getString(R.string.close)) { _, _ ->
                // 取消删除，item已经通过notifyItemChanged恢复
            }
            .show()
    }

}
