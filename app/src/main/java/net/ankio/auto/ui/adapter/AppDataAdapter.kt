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

package net.ankio.auto.ui.adapter

import androidx.core.view.isVisible
import android.util.LruCache
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import net.ankio.auto.R
import net.ankio.auto.databinding.AdapterDataBinding
import net.ankio.auto.utils.InstalledAppInfo
import net.ankio.auto.ui.api.BaseAdapter
import net.ankio.auto.ui.api.BaseViewHolder
import net.ankio.auto.ui.utils.load
import net.ankio.auto.utils.DateUtils
import net.ankio.auto.utils.getAppInfoFromPackageName
import org.ezbook.server.constant.DataType
import org.ezbook.server.db.model.AppDataModel

internal fun AppDataModel.sameRecordAs(other: AppDataModel): Boolean =
    id == other.id && time == other.time && type == other.type && app == other.app &&
        match == other.match && rule == other.rule && issue == other.issue &&
        version == other.version && data == other.data && image == other.image

class AppDataAdapter : BaseAdapter<AdapterDataBinding, AppDataModel>(
    R.layout.adapter_data, AppDataModel::sameRecordAs
) {
    private val packages = LruCache<String, Deferred<InstalledAppInfo?>>(32)

    override fun onDetachedFromRecyclerView(recyclerView: RecyclerView) {
        super.onDetachedFromRecyclerView(recyclerView)
        packages.evictAll()
    }

    companion object {
        private val RULE_NAME_REGEX = "\\[(.*?)]".toRegex()
    }

    // 事件监听器 - 让外部处理业务逻辑
    var onTestRuleClick: ((AppDataModel) -> Unit)? = null
    var onTestRuleLongClick: ((AppDataModel) -> Unit)? = null
    var onContentClick: ((AppDataModel) -> Unit)? = null

    /** 图片内容点击，仅当 data.image 非空时触发 */
    var onImageClick: ((AppDataModel) -> Unit)? = null
    var onCreateRuleClick: ((AppDataModel) -> Unit)? = null
    var onUploadDataClick: ((AppDataModel) -> Unit)? = null
    var onDeleteClick: ((AppDataModel) -> Unit)? = null

    /**
     * 从规则字符串中提取规则名称
     */
    private fun extractRuleName(rule: String): String {
        return RULE_NAME_REGEX.find(rule)?.destructured?.component1() ?: rule
    }

    override fun onInitViewHolder(holder: BaseViewHolder<AdapterDataBinding, AppDataModel>) {
        val binding = holder.binding
        fun owner() = holder.bindingAdapter as? AppDataAdapter
        binding.testRule.setOnClickListener {
            holder.item?.let { owner()?.onTestRuleClick?.invoke(it) }
        }

        // 长按测试按钮：强制使用 AI 识别
        binding.testRule.setOnLongClickListener {
            holder.item?.let { owner()?.onTestRuleLongClick?.invoke(it) }
            true
        }

        binding.content.setOnClickListener {
            holder.item?.let { owner()?.onContentClick?.invoke(it) }
        }
        binding.contentImage.setOnClickListener {
            holder.item?.let { owner()?.onImageClick?.invoke(it) }
        }

        binding.createRule.setOnClickListener {
            holder.item?.let { owner()?.onCreateRuleClick?.invoke(it) }
        }

        binding.uploadData.setOnClickListener {
            holder.item?.let { item ->
                // 直接回调上传逻辑，不再限制 AI 生成规则
                owner()?.onUploadDataClick?.invoke(item)
            }
        }

        binding.root.setOnLongClickListener {
            holder.item?.let { owner()?.onDeleteClick?.invoke(it) }
            true
        }

        binding.contentImage.clipToOutline = true
    }
    override fun onViewRecycled(holder: BaseViewHolder<AdapterDataBinding, AppDataModel>) {
        val binding = holder.binding
        binding.content.text = null
        binding.appIcon.setImageDrawable(null)
        if (binding.contentImage.isVisible) {
            Glide.with(holder.context.applicationContext).clear(binding.contentImage)
        }
        super.onViewRecycled(holder)
    }


    override fun onBindViewHolder(
        holder: BaseViewHolder<AdapterDataBinding, AppDataModel>,
        data: AppDataModel,
        position: Int
    ) {
        val binding = holder.binding
        val context = holder.context

        // PackageManager may cross Binder and decode an icon. Share one lookup per package.
        val packageName = data.app
        val info = packages.get(packageName) ?: adapterScope.async(Dispatchers.IO) {
            getAppInfoFromPackageName(packageName)
        }.also { packages.put(packageName, it) }
        binding.appIcon.setImageDrawable(null)
        binding.appName.text = packageName
        launchInAdapter {
            val app = info.await()
            if (holder.item !== data) return@launchInAdapter
            binding.appIcon.setImageDrawable(app?.icon?.constantState?.newDrawable() ?: app?.icon)
            binding.appName.text = app?.name ?: packageName
        }

        // 时间（无图标）
        binding.time.text = DateUtils.stampToDate(data.time)

        // 数据类型badge
        binding.typeBadge.text = when (data.type) {
            DataType.NOTICE -> context.getString(R.string.data_type_notice)
            DataType.DATA -> context.getString(R.string.data_type_app)
            DataType.OCR -> context.getString(R.string.data_type_ocr)
        }
        // 内容：有图片时展示图片，否则展示文本
        val hasImage = data.image.isNotBlank()
        binding.content.isVisible = !hasImage
        if (!hasImage && binding.contentImage.isVisible) {
            Glide.with(context.applicationContext).clear(binding.contentImage)
        }
        binding.contentImage.isVisible = hasImage
        if (hasImage) {
            val imgSrc = data.image
            binding.contentImage.load(imgSrc)
        } else {
            binding.content.text = data.data
        }

        // 规则相关UI状态
        val hasRule = data.isMatched()
        binding.ruleName.setText(if (hasRule) extractRuleName(data.rule) else "")
        binding.ruleName.isVisible = hasRule
        binding.uploadData.isVisible = true

        // 根据匹配状态设置按钮文案：有效匹配显示"反馈"，无效匹配显示"适配"
        binding.uploadData.setText(
            if (data.hasValidMatch()) R.string.btn_upload_feedback else R.string.btn_upload_adapter
        )
    }


    override fun areItemsSame(oldItem: AppDataModel, newItem: AppDataModel): Boolean {
        return oldItem.id == newItem.id
    }

    override fun areContentsSame(oldItem: AppDataModel, newItem: AppDataModel): Boolean {
        return oldItem == newItem
    }
}
