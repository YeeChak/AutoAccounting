/*
 * Copyright (C) 2023 ankio(ankio@ankio.net)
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
import android.view.MenuItem
import android.view.View
import androidx.appcompat.widget.SearchView
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.checkbox.MaterialCheckBox
import net.ankio.auto.R
import net.ankio.auto.adapter.AppAdapterManager
import net.ankio.auto.databinding.FragmentBillBinding
import net.ankio.auto.http.api.BillAPI
import net.ankio.auto.http.api.AssetsAPI
import net.ankio.auto.ui.adapter.LocalAssetOrder
import net.ankio.auto.storage.Logger
import net.ankio.auto.ui.adapter.BillItemAdapter
import net.ankio.auto.ui.api.BasePageFragment
import net.ankio.auto.ui.api.BaseSheetDialog
import net.ankio.auto.ui.components.MaterialSearchView
import net.ankio.auto.ui.components.WrapContentLinearLayoutManager
import net.ankio.auto.ui.dialog.BillEditorDialog
import net.ankio.auto.ui.dialog.BillMoreDialog
import net.ankio.auto.ui.dialog.BottomSheetDialogBuilder
import net.ankio.auto.ui.models.BillRow
import net.ankio.auto.ui.models.accountNames
import net.ankio.auto.ui.utils.billMenuSymbol
import net.ankio.auto.ui.models.billRows
import net.ankio.auto.ui.utils.MenuSymbol
import net.ankio.auto.ui.theme.TileTone
import net.ankio.auto.ui.utils.ListPopupUtilsGeneric
import net.ankio.auto.utils.BillTool
import net.ankio.auto.utils.PrefManager
import net.ankio.auto.utils.newManualBill
import org.ezbook.server.constant.BillState
import org.ezbook.server.constant.BillType


open class BillFragment : BasePageFragment<BillRow, FragmentBillBinding>() {
    /** 时间筛选模式：按月或全部 */
    private enum class TimeFilterMode { MONTH, ALL }

    // 同步状态筛选：初始化为全部状态
    private var syncType = mutableListOf(
        BillState.Synced.name,
        BillState.Edited.name,
        BillState.Wait2Edit.name
    )

    /** 默认按月筛选，保持现有行为不变 */
    private var timeFilterMode: TimeFilterMode = TimeFilterMode.MONTH

    private var currentYear: Int = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)
    private var currentMonth: Int =
        java.util.Calendar.getInstance().get(java.util.Calendar.MONTH) + 1

    private var searchKeyword = ""
    private var selectedAccount: String? = null
    private var selectedType: BillType? = null
    private var historyAccounts = emptySet<String>()

    override val pageSize: Int = Int.MAX_VALUE

    /**
     * 加载数据：使用服务端分组，避免客户端重复分组导致的性能问题
     */
    override suspend fun loadData(): List<BillRow> {
        val groups = if (timeFilterMode == TimeFilterMode.ALL) {
            BillAPI.listGrouped(syncType, keyword = searchKeyword)
        } else {
            BillAPI.listGrouped(syncType, currentYear, currentMonth, searchKeyword)
        }
        val accounts = groups.accountNames()
        withContext(Dispatchers.Main) { historyAccounts = accounts }
        return groups.billRows(selectedAccount, selectedType)
    }

    override fun onCreateAdapter(): RecyclerView.Adapter<*> {
        binding.statusPage.fillViewport()
        val recyclerView = binding.statusPage.contentView!!
        recyclerView.layoutManager = WrapContentLinearLayoutManager(requireContext())
        recyclerView.itemAnimator = null
        val adapter = BillItemAdapter()
        adapter.setOnItemClickListener { item ->
            BaseSheetDialog.create<BillEditorDialog>(requireContext())
                .setBillInfo(item)
                .showSyncStatus { if (uiReady()) reloadSilently() }
                .setOnConfirm(adapter::updateBill)
                .show()
        }

        // 设置长按事件
        adapter.setOnItemLongClickListener { item ->
            val bookAdapter = AppAdapterManager.adapter()
            // 手续费同步失败时，本金可能已经在远端入账。
            val canDeleteRemote = bookAdapter.canDeleteRemoteBill(item.id)
            if (!net.ankio.auto.utils.PrefManager.confirmDeleteBill && !canDeleteRemote) {
                deleteBill(item, deleteRemote = false)
            } else {
                showDeleteConfirmDialog(showRemoteDeleteOption = canDeleteRemote) { deleteRemote ->
                    deleteBill(item, deleteRemote)
                }
            }
        }

        // 设置更多按钮点击事件
        adapter.setOnMoreClickListener { item ->
            BaseSheetDialog.create<BillMoreDialog>(requireContext())
                .setBillInfo(item)
                .setOnReload {
                    it.dismiss()
                    reloadSilently()
                }
                .show()
        }

        setupFilters()
        return adapter
    }


    /**
     * 设置筛选器
     */
    private fun setupFilters() {
        setupMonthFilter()
        setupStatusFilter()
        setupAccountFilter()
        setupTypeFilter()
    }

    private fun setupAccountFilter() {
        val button = binding.inputAccountButton
        val all = getString(R.string.filter_account_all)
        button.text = selectedAccount ?: all
        button.isSelected = selectedAccount != null
        button.setOnClickListener {
            viewLifecycleOwner.lifecycleScope.launch {
                val assetAccounts = LocalAssetOrder().load(AssetsAPI.list(), persist = false)
                    .map { it.name }.filter { it.isNotBlank() }
                if (!button.isAttachedToWindow) return@launch
                // 保留历史账单中的旧账户，即使资产列表已经改名或移除。
                val options = linkedMapOf<String, String?>(all to null)
                for (name in assetAccounts + historyAccounts + listOfNotNull(selectedAccount)) {
                    options[if (name == all) "「$name」" else name] = name
                }
                ListPopupUtilsGeneric.create<String?>(requireContext())
                    .setAnchor(button)
                    .setList(options)
                    .setSelectedValue(selectedAccount)
                    .setOnItemClick { _, label, account ->
                        selectedAccount = account
                        button.text = label
                        button.isSelected = account != null
                        reload()
                    }
                    .show()
            }
        }
    }

    private fun setupTypeFilter() {
        val options = linkedMapOf(
            getString(R.string.filter_source_all) to null,
            getString(R.string.float_expend) to BillType.Expend,
            getString(R.string.float_income) to BillType.Income,
            getString(R.string.float_transfer) to BillType.Transfer
        )
        val button = binding.inputTypeButton
        button.text = options.entries.first { it.value == selectedType }.key
        button.isSelected = selectedType != null
        button.setOnClickListener {
            ListPopupUtilsGeneric.create<BillType?>(requireContext())
                .setAnchor(button)
                .setList(options)
                .setSelectedValue(selectedType)
                .setSymbol { type -> type?.let { billMenuSymbol(it) } ?: MenuSymbol(R.drawable.aa_grid) }
                .setOnItemClick { _, label, type ->
                    selectedType = type
                    button.text = label
                    button.isSelected = type != null
                    reload()
                }
                .show()
        }
    }

    /**
     * 设置月份筛选器
     */
    private fun setupMonthFilter() {
        updateMonthFilterLabel()
        binding.inputMonthButton.setOnClickListener {
            val filterOptions = linkedMapOf(
                getString(R.string.filter_time_month) to TimeFilterMode.MONTH,
                getString(R.string.filter_time_all) to TimeFilterMode.ALL,
            )
            ListPopupUtilsGeneric.create<TimeFilterMode>(requireContext())
                .setAnchor(it)
                .setList(filterOptions)
                .setSelectedValue(timeFilterMode)
                .setSymbol { MenuSymbol(if (it == TimeFilterMode.MONTH) R.drawable.aa_time else R.drawable.aa_archive) }
                .setOnItemClick { _, _, mode ->
                    if (mode == TimeFilterMode.MONTH) {
                        showMonthPickerDialog()
                    } else {
                        timeFilterMode = TimeFilterMode.ALL
                        updateMonthFilterLabel()
                        reload()
                    }
                }
                .show()
        }
    }

    /** 显示月份选择弹窗，并在确认后更新筛选条件 */
    private fun showMonthPickerDialog() {
        BaseSheetDialog.create<net.ankio.auto.ui.dialog.DateTimePickerDialog>(requireContext())
            .setTitle(getString(R.string.select_month))
            .setYearMonthOnly(true)
            .setOnDateTimeSelected { year, month, _, _, _ ->
                timeFilterMode = TimeFilterMode.MONTH
                currentYear = year
                currentMonth = month
                updateMonthFilterLabel()
                reload()
            }
            .show()
    }

    /** 按当前筛选模式刷新时间筛选按钮文案 */
    private fun updateMonthFilterLabel() {
        binding.inputMonthButton.text = if (timeFilterMode == TimeFilterMode.ALL) {
            getString(R.string.filter_time_all)
        } else {
            formatMonthLabel(currentYear, currentMonth)
        }
    }

    /**
     * 设置状态筛选器
     */
    private fun setupStatusFilter() {
        val statusItems = linkedMapOf(
            getString(R.string.filter_type_all) to null,
            getString(R.string.item_synced) to BillState.Synced,
            getString(R.string.item_wait_sync) to BillState.Edited,
            getString(R.string.item_wait_edit) to BillState.Wait2Edit
        )
        val selected = syncType.singleOrNull()
        binding.inputStatusButton.isSelected = selected != null
        binding.inputStatusButton.text = statusItems.entries
            .firstOrNull { selected != null && it.value?.name == selected }?.key
            ?: getString(R.string.filter_status_all)
        binding.inputStatusButton.setOnClickListener { anchorView ->
            ListPopupUtilsGeneric.create<BillState?>(requireContext())
                .setAnchor(anchorView)
                .setList(statusItems)
                .setSelectedValue(statusItems.values.firstOrNull { it?.name == syncType.singleOrNull() })
                .setSymbol {
                    when (it) {
                        BillState.Synced -> MenuSymbol(R.drawable.aa_tick, TileTone.Green)
                        BillState.Edited -> MenuSymbol(R.drawable.aa_refresh, TileTone.Amber)
                        BillState.Wait2Edit -> MenuSymbol(R.drawable.aa_edit, TileTone.Violet)
                        else -> MenuSymbol(R.drawable.aa_grid, TileTone.Quiet)
                    }
                }
                .setOnItemClick { _, key, state ->
                    updateSyncTypeFilter(state)
                    binding.inputStatusButton.isSelected = state != null
                    binding.inputStatusButton.text = if (state == null) getString(R.string.filter_status_all) else key
                    reload()
                }
                .show()
        }
    }

    /**
     * 更新同步状态筛选
     */
    private fun updateSyncTypeFilter(state: BillState?) {
        syncType.clear()
        if (state != null) {
            syncType.add(state.name)
        } else {
            // 全部：包含三种状态
            syncType.add(BillState.Synced.name)
            syncType.add(BillState.Edited.name)
            syncType.add(BillState.Wait2Edit.name)
        }
    }

    /** 将年月格式化为 "YYYY-MM" */
    private fun formatMonthLabel(year: Int, month: Int): String {
        val mm = if (month < 10) "0$month" else "$month"
        return "$year-$mm"
    }

    /**
     * 删除账单
     * 抽取删除逻辑，消除重复代码
     */
    private fun deleteBill(
        item: org.ezbook.server.db.model.BillInfoModel,
        deleteRemote: Boolean
    ) {
        val bookAdapter = AppAdapterManager.adapter()
        launch {
            if (deleteRemote && (!bookAdapter.canDeleteRemoteBill(item.id) ||
                    !bookAdapter.deleteRemoteBillSuspend(item.id))) return@launch
            BillAPI.remove(item.id)
            if (!deleteRemote) bookAdapter.onLocalBillRemoved(item.id)
            if (uiReady()) reloadSilently()
        }
    }

    /**
     * 显示删除确认对话框
     */
    private fun showDeleteConfirmDialog(showRemoteDeleteOption: Boolean, onConfirm: (Boolean) -> Unit) {
        val checkbox = if (showRemoteDeleteOption) {
            MaterialCheckBox(requireContext()).apply {
                setText(R.string.ezb_delete_remote_option)
                isChecked = true
                setPaddingRelative(0, (12 * resources.displayMetrics.density).toInt(), 0, 0)
            }
        } else null
        BaseSheetDialog.create<BottomSheetDialogBuilder>(requireContext())
            .setTitleInt(R.string.delete_title)
            .setMessage(R.string.delete_bill_message)
            .apply { if (checkbox != null) addCustomView(checkbox) }
            .setPositiveButton(R.string.sure_msg) { _, _ -> onConfirm(checkbox?.isChecked == true) }
            .setNegativeButton(R.string.cancel_msg) { _, _ -> }
            .show()
    }

    override fun onReturnToView() = reloadSilently()


    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.swipeRefreshLayout.isEnabled = false

        // 顶部菜单事件监听
        binding.topAppBar.menu.findItem(R.id.item_manual_bill).setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        binding.topAppBar.setOnMenuItemClickListener {
            when (it.itemId) {
                R.id.item_manual_bill -> {
                    BaseSheetDialog.create<BillEditorDialog>(requireContext())
                        .setBillInfo(newManualBill(PrefManager.defaultBook))
                        .setOnConfirm { if (uiReady()) reloadSilently() }
                        .show()
                    true
                }

                R.id.item_sync -> {
                    BillTool.syncBills()
                    true
                }

                R.id.item_clear -> {
                    showClearDataDialog()
                    true
                }

                else -> false
            }
        }
        setUpSearch()
    }

    private fun setUpSearch() {
        val searchItem = binding.topAppBar.menu.findItem(R.id.action_search) ?: return
        val searchView = searchItem.actionView as? MaterialSearchView ?: return

        searchView.setOnQueryTextListener(object : SearchView.OnQueryTextListener {
            override fun onQueryTextSubmit(query: String?): Boolean = true
            override fun onQueryTextChange(newText: String?): Boolean {
                val query = newText.orEmpty()
                if (query == searchKeyword) return true
                searchKeyword = query
                searchChanged()
                return true
            }
        })

        // 监听搜索框展开和收起
        searchItem.setOnActionExpandListener(object : MenuItem.OnActionExpandListener {
            override fun onMenuItemActionExpand(item: MenuItem): Boolean = true
            override fun onMenuItemActionCollapse(item: MenuItem): Boolean {
                searchKeyword = ""
                reloadSilently()
                return true
            }
        })
    }

    // 抽取删除数据的逻辑
    private fun showClearDataDialog() {
        BaseSheetDialog.create<BottomSheetDialogBuilder>(requireContext())
            .setTitle(getString(R.string.delete_data))
            .setMessage(getString(R.string.delete_msg))
            .setPositiveButton(getString(R.string.sure_msg)) { _, _ ->
                Logger.i("清空账单数据")
                launch {
                    BillAPI.clear()
                    AppAdapterManager.adapter().onLocalBillsCleared()
                    reload()
                }
            }
            .setNegativeButton(requireActivity().getString(R.string.cancel_msg)) { _, _ -> }
            .show()
    }
}
