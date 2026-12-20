/*
 * Copyright (C) 2024 ankio(ankio@ankio.net)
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

package net.ankio.auto.ui.adapter

import android.os.Bundle
import android.view.View
import androidx.fragment.app.Fragment
import androidx.navigation.findNavController
import androidx.core.view.isVisible
import com.google.gson.Gson
import net.ankio.auto.R
import net.ankio.auto.databinding.AdapterDataRuleBinding
import net.ankio.auto.http.api.RuleManageAPI
import net.ankio.auto.ui.api.BaseAdapter
import net.ankio.auto.ui.api.BaseSheetDialog
import net.ankio.auto.ui.api.BaseViewHolder
import net.ankio.auto.ui.dialog.BottomSheetDialogBuilder
import net.ankio.auto.ui.utils.ToastUtils
import org.ezbook.server.db.model.RuleModel

internal fun RuleModel.sameRuleAs(other: RuleModel): Boolean =
    id == other.id && updateAt == other.updateAt && enabled == other.enabled &&
        autoRecord == other.autoRecord && app == other.app && type == other.type &&
        name == other.name && systemRuleName == other.systemRuleName &&
        creator == other.creator && struct == other.struct && js == other.js

/**
 * 数据规则适配器
 * @param fragment 宿主Fragment，用于显示对话框和导航
 */
class DataRuleAdapter(
    private val fragment: Fragment
) : BaseAdapter<AdapterDataRuleBinding, RuleModel>(
    R.layout.adapter_data_rule, RuleModel::sameRuleAs
) {
    override fun onInitViewHolder(holder: BaseViewHolder<AdapterDataRuleBinding, RuleModel>) {
        val binding = holder.binding

        // 编辑按钮
        binding.editButton.setOnClickListener {
            val adapter = holder.bindingAdapter as? DataRuleAdapter ?: return@setOnClickListener
            holder.item?.let { rule -> adapter.navigateToRuleEdit(it, rule) }
        }

        // 删除按钮
        binding.deleteButton.setOnClickListener {
            val adapter = holder.bindingAdapter as? DataRuleAdapter ?: return@setOnClickListener
            holder.item?.let { rule -> adapter.showDeleteConfirmDialog(rule) }
        }
    }

    /**
     * 导航到规则编辑页面
     * 传递规则数据给编辑页面进行修改
     */
    private fun navigateToRuleEdit(view: View, rule: RuleModel) {
        val bundle = Bundle().apply {
            putString("rule", Gson().toJson(rule))
        }
        // 使用目的地 ID 导航，避免当前目的地为 NavGraph 时解析不到 action
        view.findNavController().navigate(R.id.RuleEditV3Fragment, bundle)
    }

    /**
     * 显示删除确认对话框
     * 确认后删除规则并刷新列表
     */
    private fun showDeleteConfirmDialog(rule: RuleModel) {
        BaseSheetDialog.create<BottomSheetDialogBuilder>(fragment.requireContext())
            .setTitle(fragment.getString(R.string.delete_rule_title))
            .setMessage(fragment.getString(R.string.delete_rule_message, rule.name))
            .setNegativeButton(fragment.getString(R.string.cancel)) { _, _ -> }
            .setPositiveButton(fragment.getString(R.string.delete)) { _, _ ->
                deleteRule(rule)
            }
            .show()
    }

    override fun onViewRecycled(holder: BaseViewHolder<AdapterDataRuleBinding, RuleModel>) {
        holder.binding.enable.setOnCheckedChangeListener(null)
        holder.binding.autoRecord.setOnCheckedChangeListener(null)
        super.onViewRecycled(holder)
    }

    /**
     * 执行规则删除操作
     */
    private fun deleteRule(rule: RuleModel) {
        launchInAdapter {
            RuleManageAPI.delete(rule.id)
            ToastUtils.info(R.string.rule_deleted_successfully)
        }
        removeItem(rule)
    }

    override fun onBindViewHolder(
        holder: BaseViewHolder<AdapterDataRuleBinding, RuleModel>,
        data: RuleModel,
        position: Int
    ) {
        val binding = holder.binding

        // 判断规则类型：系统规则（云端）vs 用户规则（本地）
        val isSystemRule = data.creator == "system"

        // 设置规则名称
        binding.ruleName.text = data.name
        val context = binding.root.context
        binding.enable.contentDescription = context.getString(R.string.rule_enable_label, data.name)
        binding.autoRecord.contentDescription = context.getString(R.string.rule_auto_label, data.name)
        if (!isSystemRule) {
            binding.editButton.contentDescription = context.getString(R.string.rule_action_edit, data.name)
            binding.deleteButton.contentDescription = context.getString(R.string.rule_action_remove, data.name)
        }

        // 设置规则类型标签 - 简单的TextView，清晰地告诉用户这是什么类型的规则
        binding.ruleType.setText(if (isSystemRule) R.string.rule_type_cloud else R.string.rule_type_local)

        // 设置数据类型标签 - 区分 APP/通知/OCR
        setDataTypeTag(binding, data.type)

        // 设置规则描述 - 优先使用数据库中的description字段，否则智能生成
        val hint = generateRuleDescription(data)
        binding.ruleDescription.isVisible = hint != null
        if (hint != null) binding.ruleDescription.setText(hint)

        // 设置启用开关
        binding.enable.setOnCheckedChangeListener(null) // 先移除监听器避免触发
        binding.enable.isChecked = data.enabled
        binding.enable.setOnCheckedChangeListener { _, isChecked ->
            val item = holder.item!!
            item.enabled = isChecked
            launchInAdapter {
                RuleManageAPI.update(item)
                val statusText =
                    if (isChecked) R.string.rule_enabled_successfully else R.string.rule_disabled_successfully
                ToastUtils.info(statusText)
            }
        }

        // 设置自动记账Chip - 使用更清晰的文字
        binding.autoRecord.setOnCheckedChangeListener(null)
        binding.autoRecord.isChecked = data.autoRecord
        binding.autoRecord.setOnCheckedChangeListener { _, isChecked ->
            val item = holder.item!!
            item.autoRecord = isChecked
            launchInAdapter {
                RuleManageAPI.update(item)
                val statusText =
                    if (isChecked) R.string.auto_record_enabled_successfully else R.string.auto_record_disabled_successfully
                ToastUtils.info(statusText)
            }
        }

        // 设置操作按钮 - 系统规则不提供操作，用户规则可编辑/删除
        binding.actionButtons.visibility = if (isSystemRule) View.GONE else View.VISIBLE
    }

    override fun areItemsSame(oldItem: RuleModel, newItem: RuleModel): Boolean {
        return oldItem.id == newItem.id
    }

    override fun areContentsSame(oldItem: RuleModel, newItem: RuleModel): Boolean {
        return oldItem == newItem
    }

    /**
     * 设置数据类型标签
     * 根据规则类型设置不同的文本和颜色，提升视觉识别度
     *
     * 数据结构驱动：rule.type → 标签文本 + Material You 主题色
     * 消除特殊情况：使用统一的颜色解析方法
     *
     * @param binding ViewBinding
     * @param type 数据类型（app/notice/ocr）
     */
    private fun setDataTypeTag(binding: AdapterDataRuleBinding, type: String) {
        val label = when (type.lowercase()) {
            "data" -> R.string.data_type_app
            "notice" -> R.string.data_type_notice
            "ocr" -> R.string.data_type_ocr
            else -> null
        }
        binding.dataType.isVisible = label != null
        if (label != null) binding.dataType.setText(label)
    }

    private fun generateRuleDescription(rule: RuleModel): Int? = when {
        rule.type.equals("ocr", true) -> null
        rule.app.contains("com.tencent.mm") && rule.type.equals("notice", true) -> R.string.rule_desc_wechat_notice
        rule.app.contains("com.eg.android.AlipayGphone") -> R.string.rule_desc_alipay_app
        rule.app.contains("com.android.phone") -> R.string.rule_desc_sms_hint
        rule.type.equals("notice", true) -> R.string.rule_desc_other_notice
        else -> null
    }
}
