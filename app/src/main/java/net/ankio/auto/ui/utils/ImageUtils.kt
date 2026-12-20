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

package net.ankio.auto.ui.utils

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.Drawable
import android.widget.ImageView
import androidx.core.content.ContextCompat
import com.bumptech.glide.Glide
import net.ankio.auto.ui.theme.DynamicColors as ThemeColor
import net.ankio.auto.R
import net.ankio.auto.autoApp
import net.ankio.auto.http.api.AssetsAPI
import net.ankio.auto.http.api.CategoryAPI
import org.ezbook.server.db.model.AssetsModel
import org.ezbook.server.db.model.CategoryModel

/**
 * 资源工具类，提供各种图标和图片的加载功能
 * 基于Glide实现，支持base64和网络图片
 *
 * 合并了原ResUtils.kt的功能：
 * - 主题颜色转换
 * - Drawable资源获取
 * - 账本封面加载
 */

// ================================
// 主题和资源扩展函数（来自ResUtils.kt）
// ================================

/**
 * 将Material Design颜色属性转换为当前主题下的实际颜色值
 * @return 当前主题下的颜色值
 */
fun Int.toThemeColor(): Int = ThemeColor.resolve(this)

fun Int.resToColor(): Int = ContextCompat.getColor(autoApp, this)
/**
 * 将资源ID转换为Drawable对象
 * @return Drawable对象，可能为null
 */
fun Int.toDrawable(): Drawable? {
    return autoApp.getDrawable(this)
}

fun ImageView.loadBookCover(icon: String?) {
    if (icon.isNullOrBlank()) {
        Glide.with(this).clear(this)
        setImageResource(R.drawable.aa_book_cover)
        return
    }
    Glide.with(this).load(icon)
        .placeholder(R.drawable.aa_book_cover)
        .error(R.drawable.aa_book_cover)
        .into(this)
}

// ================================
// 图片加载扩展函数
// ================================

/**
 * 给任意 ImageView 加载图片。
 *
 * @param src  图片源：可为 data:image;base64、http/https URL，或 null/空串
 * @param defaultResId 占位 & 错误图资源 id
 */
fun ImageView.load(
    src: String?,
    defaultResId: Int? = null,
) {

    var glide = Glide.with(this)
        .load(
            when {
                src.isNullOrBlank() -> defaultResId          // 空串直接用占位图
                else -> src                   // 普通 URL
            }
        )
        .error(defaultResId)
    if (defaultResId != null) {
        glide = glide.fallback(defaultResId)
    }
    glide.into(this)
}

/** Keep the native fallback on screen while explicit ledger artwork loads. */
internal fun ImageView.showCategory(art: CategoryArt, tint: Boolean = true) {
    val old = getTag(R.id.aa_category_request) as? CategoryArt
    setTag(R.id.aa_category_request, art)
    if (old == art) return
    if (old?.source != null) Glide.with(this).clear(this)
    val icon = art.symbol
    if (tint) {
        clearColorFilter()
        imageTintList = ColorStateList.valueOf(context.getColor(icon.tone.ink))
        if (background != null) backgroundTintList = ColorStateList.valueOf(context.getColor(icon.tone.surface))
    }
    if (art.source == null) {
        setImageResource(icon.drawable)
    } else {
        Glide.with(this).load(art.source).placeholder(icon.drawable).error(icon.drawable).into(this)
    }
}

fun ImageView.setCategoryIcon(categoryModel: CategoryModel) {
    showCategory(LocalCategoryIcons().art(categoryModel))
}

/** A delayed lookup must not repaint another bill after a row or an editor has been reused. */
suspend fun ImageView.setCategoryIcon(
    name: String,
    bookId: String = "",
    type: String = "",
) {
    val preview = CategoryArt(CategoryIcon.forName(name))
    showCategory(preview)
    val leaf = CategoryIcon.leaf(name)
    if (leaf.isEmpty()) return
    val item = CategoryAPI.getByName(leaf, bookId, type) ?: return
    if (getTag(R.id.aa_category_request) === preview) {
        showCategory(LocalCategoryIcons().art(item, CategoryIcon.parent(name)))
    }
}

/**
 * ImageView扩展函数：设置资产图标
 * @param assetsModel 资产数据模型
 */
fun ImageView.setAssetIcon(assetsModel: AssetsModel) {
    setAccountIcon(assetsModel.name, assetsModel.icon)
}

/**
 * ImageView扩展函数：根据URI设置资产图标
 * @param uri 图片URI
 */
fun ImageView.setAssetIcon(uri: String) {
    this.load(uri, R.drawable.default_asset)
}

/**
 * ImageView扩展函数：根据资产名称设置资产图标
 * @param name 资产名称
 */
suspend fun ImageView.setAssetIconByName(name: String) {
    setAccountIcon(name)
    if (name.isBlank()) return
    val icon = AssetsAPI.getByName(name)?.icon
    if (!icon.isNullOrBlank() && getTag(R.id.account_icon_name) == name) {
        setAccountIcon(name, icon)
    }
}

/** Bind immediately, then let an explicitly chosen icon take precedence. */
internal fun ImageView.setAccountIcon(name: String, icon: String? = null) {
    setTag(R.id.account_icon_name, name)
    val bundled = icon?.let(AccountIcons::bundled)
    if (icon.isNullOrBlank() || bundled != null) {
        // An older remote icon must not replace this row after recycling.
        Glide.with(this).clear(this)
        setImageResource(bundled ?: AccountIcons.forName(name))
        return
    }
    val fallback = AccountIcons.forName(name)
    Glide.with(this).load(icon).placeholder(fallback).error(fallback).into(this)
}
