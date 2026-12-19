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

package net.ankio.auto.ui.activity

import android.animation.Animator
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import androidx.core.view.children
import androidx.core.view.updateLayoutParams
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.navigation.fragment.FragmentNavigator
import androidx.recyclerview.widget.RecyclerView
import androidx.activity.viewModels
import androidx.core.net.toUri
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.NavHostFragment
import androidx.navigation.ui.setupWithNavController
import kotlinx.coroutines.launch
import net.ankio.auto.App
import net.ankio.auto.R
import net.ankio.auto.databinding.ActivityMainBinding
import net.ankio.auto.storage.backup.BackupManager
import net.ankio.auto.ui.api.BaseActivity
import net.ankio.auto.ui.api.BaseSheetDialog
import net.ankio.auto.ui.dialog.UpdateDialog
import net.ankio.auto.ui.vm.HomeActivityVm
import net.ankio.auto.update.AppUpdateHelper
import net.ankio.auto.update.RuleUpdateHelper
import net.ankio.auto.utils.CustomTabsHelper

class HomeActivity : BaseActivity() {
    private val vm: HomeActivityVm by viewModels()
    internal val rowPool = RecyclerView.RecycledViewPool()
    private var showBar = true
    private var tabs = emptySet<String>()

    private val binding: ActivityMainBinding by lazy {
        ActivityMainBinding.inflate(layoutInflater)
    }

    /** 注册 VM 的 LiveData 观察，用于展示规则/应用更新弹窗 */
    private fun setupUpdateListeners() {
        vm.appUpdateModel.observe(this) { model ->
            if (model == null) return@observe
            vm.consumeAppUpdate()
            BaseSheetDialog.create<UpdateDialog>(this)
                .setUpdateModel(model)
                .setRuleTitle(getString(R.string.app))
                .setOnClickUpdate {
                    CustomTabsHelper.launchUrl(AppUpdateHelper.apkUrl(model).toUri())
                }
                .show()
        }

        vm.ruleUpdateModel.observe(this) { model ->
            if (model == null) return@observe
            vm.consumeRuleUpdate()
            BaseSheetDialog.create<UpdateDialog>(this)
                .setUpdateModel(model)
                .setRuleTitle(getString(R.string.rule))
                .setOnClickUpdate {
                    lifecycleScope.launch {
                        RuleUpdateHelper.updateRule(this@HomeActivity, model)
                        vm.refreshStatus(this@HomeActivity)
                    }
                }
                .show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        setupUpdateListeners()
        val navHostFragment = supportFragmentManager
            .findFragmentById(R.id.nav_host_fragment) as NavHostFragment?
            ?: throw IllegalStateException("NavHostFragment not found")
        val navController = navHostFragment.navController
        val bar = binding.bottomNavigation
        val pages = navHostFragment.childFragmentManager
        tabs = bar.menu.children.map { item ->
            (navController.graph.findNode(item.itemId) as FragmentNavigator.Destination).className
        }.toSet()

        // Only top-level pages reserve space for the bar. Detail pages lay out at their
        // final height immediately, even while the previous page is still fading out.
        fun insetTab(fragment: Fragment, view: View) {
            if (fragment.javaClass.name !in tabs) return
            val params = view.layoutParams as? ViewGroup.MarginLayoutParams ?: return
            if (params.bottomMargin != bar.height) {
                view.updateLayoutParams<ViewGroup.MarginLayoutParams> { bottomMargin = bar.height }
            }
        }
        bar.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top != oldBottom - oldTop) {
                pages.fragments.forEach { page -> page.view?.let { insetTab(page, it) } }
            }
        }
        pages.registerFragmentLifecycleCallbacks(object : FragmentManager.FragmentLifecycleCallbacks() {
            override fun onFragmentViewCreated(
                fm: FragmentManager, f: Fragment, v: View, savedInstanceState: Bundle?
            ) {
                insetTab(f, v)
            }
        }, false)

        bar.setupWithNavController(navController)
        bar.setOnItemReselectedListener { /* Keep scroll position and any active search. */ }
        navController.addOnDestinationChangedListener { _, destination, _ ->
            setBarVisible(bar.menu.findItem(destination.id) != null)
        }
    }

    // FragmentManager owns this animator, including cancellation during a fast pop.
    // Only move the page root. Inner pagers and dialog animations remain independent.
    internal fun pageAnimator(fragment: Fragment, enter: Boolean): Animator? {
        if (fragment.parentFragment !is NavHostFragment || !binding.bottomNavigation.isLaidOut) {
            return null
        }
        val page = fragment.view ?: return null
        val alpha = if (enter) PropertyValuesHolder.ofFloat(View.ALPHA, 0f, 1f)
            else PropertyValuesHolder.ofFloat(View.ALPHA, page.alpha, 0f)
        val isTab = fragment.javaClass.name in tabs
        val motion = if (isTab) {
            ObjectAnimator.ofPropertyValuesHolder(page, alpha)
        } else {
            val direction = if (page.layoutDirection == View.LAYOUT_DIRECTION_RTL) -1 else 1
            val offset = 18f * resources.displayMetrics.density * direction
            val slide = if (enter) PropertyValuesHolder.ofFloat(View.TRANSLATION_X, offset, 0f)
                else PropertyValuesHolder.ofFloat(View.TRANSLATION_X, page.translationX, offset)
            ObjectAnimator.ofPropertyValuesHolder(page, alpha, slide)
        }
        motion.duration = when {
            !enter -> 125L
            isTab -> 165L
            else -> 200L
        }
        motion.interpolator = DecelerateInterpolator()
        return motion
    }

    private fun setBarVisible(visible: Boolean) {
        if (visible == showBar) return
        showBar = visible
        val bar = binding.bottomNavigation
        bar.animate().cancel()
        if (!bar.isLaidOut) {
            bar.visibility = if (visible) View.VISIBLE else View.INVISIBLE
            bar.translationY = 0f
            return
        }
        if (visible && bar.visibility != View.VISIBLE) bar.translationY = bar.height.toFloat()
        bar.visibility = View.VISIBLE
        bar.animate()
            .translationY(if (visible) 0f else bar.height.toFloat())
            .setInterpolator(DecelerateInterpolator())
            .setDuration(if (visible) 190 else 150)
            .withEndAction { if (!showBar) bar.visibility = View.INVISIBLE }
            .start()
    }

    override fun onResume() {
        super.onResume()
        vm.startSyncUpdateTask()
    }

    override fun onStop() {
        super.onStop()
        vm.startAutoBackup()
    }

    override fun onDestroy() {
        binding.bottomNavigation.animate().cancel()
        super.onDestroy()
        rowPool.clear()
    }
}
