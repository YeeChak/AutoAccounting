package net.ankio.auto.ui.api

import android.animation.ValueAnimator
import android.os.Bundle
import android.os.SystemClock
import android.os.Parcelable
import android.view.View
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import androidx.viewbinding.ViewBinding
import kotlinx.coroutines.Job
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.ankio.auto.R
import net.ankio.auto.ui.activity.HomeActivity
import net.ankio.auto.storage.Logger
import net.ankio.auto.ui.components.StatusPage
import net.ankio.auto.ui.theme.DynamicColors
import net.ankio.auto.utils.CoroutineUtils.withIO
import kotlin.coroutines.cancellation.CancellationException

/**
 * 基础分页Fragment抽象类
 *
 * 提供通用的分页加载功能，包括：
 * - 下拉刷新
 * - 上拉加载更多
 * - 加载状态管理
 * - 错误处理和空状态显示
 *
 * @param T 数据项的类型
 * @param VB ViewBinding的类型
 */
abstract class BasePageFragment<T, VB : ViewBinding> : BaseFragment<VB>() {

    /** 当前页码，从1开始 */
    var page = 1

    /** 每页数据条数 */
    open val pageSize = 100

    /**
     * 加载数据的抽象方法，子类需要实现
     * @return 返回当前页的数据列表
     */
    abstract suspend fun loadData(): List<T>

    /**
     * 创建RecyclerView适配器的抽象方法，子类需要实现
     * @return 返回适配器实例
     */
    abstract fun onCreateAdapter(): RecyclerView.Adapter<*>

    /** 是否正在加载数据 */
    protected var isLoading = false

    protected var loadJob: Job? = null
    private var indicatorJob: Job? = null
    private var searchJob: Job? = null
    private var firstLoad = true

    /** Rule lists first need a selected application. */
    protected open val loadOnCreate = true

    /** 是否还有更多数据可以加载 */
    private var hasMoreData = true

    /** 状态页面组件，用于显示加载、错误、空状态 */
    private var _statusPage: StatusPage? = null

    /** 下拉刷新组件 */
    private var _swipeRefreshLayout: SwipeRefreshLayout? = null

    /** RecyclerView实例 */
    private var recyclerView: RecyclerView? = null

    /** 适配器实例 */
    private var adapter: RecyclerView.Adapter<*>? = null

    private var baseAdapter: BaseAdapter<*, T>? = null

    /** RecyclerView滚动位置状态 */
    private var recyclerViewState: Parcelable? = null



    /** 状态页面的公共访问器 */
    val statusPage get() = _statusPage!!

    /** 下拉刷新组件的公共访问器 */
    val swipeRefreshLayout get() = _swipeRefreshLayout!!

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        firstLoad = true

        // 初始化核心UI组件
        initializeComponents(view)

        // 设置适配器和数据绑定
        setupAdapter()

        // 配置事件监听器
        setupEventListeners()

        // 如果已有数据（例如从其他Fragment返回后视图重建），直接展示并恢复滚动位置
        if (baseAdapter?.itemCount ?: 0 > 0) {
            statusPage.showContent()
            restoreScrollPosition()
        } else if (loadOnCreate) {
            showLoadingIfSlow()
            resetPage()
            loadDataInside()
        }
    }

    /**
     * 初始化核心UI组件
     * 获取StatusPage和SwipeRefreshLayout的引用并配置关联关系
     */
    private fun initializeComponents(view: View) {
        _statusPage = view.findViewById(R.id.status_page)
        _swipeRefreshLayout = view.findViewById(R.id.swipe_refresh_layout)
        _swipeRefreshLayout?.setColorSchemeColors(
            DynamicColors.Primary,
            DynamicColors.PrimaryContainer
        )
        // 关联下拉刷新组件到状态页面
        statusPage.swipeRefreshLayout = _swipeRefreshLayout
    }

    private fun showLoadingIfSlow() {
        indicatorJob?.cancel()
        indicatorJob = viewLifecycleOwner.lifecycleScope.launch {
            delay(160)
            if (isLoading) statusPage.showLoading()
        }
    }

    /**
     * 设置RecyclerView适配器
     * 创建适配器实例并绑定到RecyclerView
     */
    private fun setupAdapter() {
        adapter = onCreateAdapter()
        recyclerView = statusPage.contentView
        @Suppress("UNCHECKED_CAST")
        baseAdapter = adapter as? BaseAdapter<*, T>
        if ((baseAdapter?.sharedRowLayout ?: 0) != 0) {
            (activity as? HomeActivity)?.let { recyclerView?.setRecycledViewPool(it.rowPool) }
            recyclerView?.swapAdapter(adapter, true)
        } else {
            recyclerView?.adapter = adapter
        }
    }

    /** Spread expensive first-screen inflation across the entrance, never during a refresh. */
    private suspend fun prepareRows(count: Int) {
        val list = recyclerView ?: return
        val rows = baseAdapter ?: return
        val type = rows.sharedRowLayout
        // With an independent host a new tab can already be RESUMED before its
        // first response arrives. Limit this to its first load, never a refresh.
        if (!rows.prepareFirstRows || rows.itemCount > 0 || !ValueAnimator.areAnimatorsEnabled()) return
        val pool = list.recycledViewPool
        val missing = minOf(count, 4) - pool.getRecycledViewCount(type)
        if (missing <= 0) return
        val start = SystemClock.uptimeMillis()
        repeat(missing) {
            awaitFrame()
            if (!isVisible || !list.isAttachedToWindow || SystemClock.uptimeMillis() - start > 60) return
            pool.putRecycledView(rows.createViewHolder(list, type))
        }
        // Let the last inflation finish before binding the whole viewport.
        if (SystemClock.uptimeMillis() - start < 60) awaitFrame()
    }

    /**
     * 配置所有事件监听器
     * 包括下拉刷新和上拉加载更多
     */
    private fun setupEventListeners() {
        bindLoadDataEvent()
        bindLoadMoreEvent()
    }

    override fun onDestroyView() {
        // 彻底清理资源，防止内存泄漏
        cleanupResources()
        super.onDestroyView()
    }

    /**
     * 清理所有资源引用
     * 移除监听器并置空引用，确保Fragment销毁时无内存泄漏
     */
    private fun cleanupResources() {
        loadJob?.cancel()
        loadJob = null
        isLoading = false
        indicatorJob?.cancel()
        searchJob?.cancel()
        recyclerView?.clearOnScrollListeners()
        // Compatible detach keeps only explicitly reusable rows in the activity pool.
        if ((baseAdapter?.sharedRowLayout ?: 0) != 0) {
            recyclerView?.swapAdapter(null, true)
        } else {
            recyclerView?.adapter = null
        }
        _statusPage = null
        _swipeRefreshLayout = null
        recyclerView = null
        adapter = null
        baseAdapter = null
        recyclerViewState = null
    }

    /**
     * 重置分页状态
     * 清空页码、数据和适配器，为新的数据加载做准备
     */
    protected fun resetPage() {
        page = 1
        hasMoreData = true
        baseAdapter?.updateItems(emptyList())
    }

    fun reload() = restartLoad(silent = false)

    /** Keep the current content until the replacement is ready, including an empty result. */
    fun reloadSilently() = restartLoad(silent = true)

    protected fun searchChanged() {
        searchJob?.cancel()
        loadJob?.cancel()
        searchJob = viewLifecycleOwner.lifecycleScope.launch {
            delay(250)
            searchJob = null
            reloadSilently()
        }
    }

    private fun restartLoad(silent: Boolean) {
        if (!uiReady()) return
        searchJob?.cancel()
        indicatorJob?.cancel()
        loadJob?.cancel()
        isLoading = false
        if (silent) {
            page = 1
            hasMoreData = true
        } else {
            resetPage()
            showLoadingIfSlow()
        }
        loadDataInside()
    }

    /**
     * 内部数据加载核心方法
     * 负责协调异步数据加载、状态更新和错误处理
     *
     * @param callback 加载完成后的回调，参数为(是否成功, 是否还有更多数据)
     */
    protected open fun loadDataInside(callback: ((success: Boolean, hasMore: Boolean) -> Unit)? = null) {
        // 防护检查：Fragment状态和重复加载
        if (!uiReady() || isLoading) {
            Logger.d("数据加载中止：Fragment未添加或正在加载中")
            callback?.invoke(false, hasMoreData)
            return
        }

        isLoading = true
        Logger.d("开始加载数据：第${page}页")

        val prepareFirstPage = firstLoad && page == 1
        firstLoad = false
        loadJob = viewLifecycleOwner.lifecycleScope.launch {
            val currentJob = coroutineContext[kotlinx.coroutines.Job]

            try {
                // 在IO线程中执行数据加载，避免阻塞UI
                val resultData = withIO { loadData() }
                if (prepareFirstPage && resultData.isNotEmpty()) {
                    indicatorJob?.cancel()
                    prepareRows(resultData.size)
                }

                // 根据加载结果更新UI状态
                if (resultData.isEmpty()) {
                    Logger.d("第${page}页无数据返回")
                    if (page == 1) {
                        baseAdapter?.updateItems(emptyList())
                        statusPage.showEmpty()
                    }
                    hasMoreData = false
                    callback?.invoke(true, false)
                } else {
                    Logger.d("第${page}页加载成功：${resultData.size}条数据")
                    if (page == 1) baseAdapter?.updateItems(resultData)
                    else baseAdapter?.submitItems(resultData)
                    statusPage.showContent()
                    hasMoreData = resultData.size >= pageSize
                    callback?.invoke(true, hasMoreData)
                    restoreScrollPosition()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (page == 1) {
                    baseAdapter?.updateItems(emptyList())
                    statusPage.showError()
                }
                callback?.invoke(false, hasMoreData)
            } finally {
                if (loadJob === currentJob) {
                    indicatorJob?.cancel()
                    isLoading = false
                    loadJob = null
                }
            }
        }

    }


    /**
     * 绑定下拉刷新事件
     * 设置合理的触发距离和防重复处理
     */
    private fun bindLoadDataEvent() {
        swipeRefreshLayout.setDistanceToTriggerSync(200)
        swipeRefreshLayout.setOnRefreshListener {
            if (isLoading) {
                Logger.d("下拉刷新忽略：正在加载中")
                return@setOnRefreshListener
            }

            Logger.d("触发下拉刷新")
            reload()
        }
    }

    /**
     * 绑定上拉加载更多事件
     * 智能预加载：距离底部5个item时触发加载
     */
    private fun bindLoadMoreEvent() {
        val recyclerView = statusPage.contentView ?: return
        recyclerView.clearOnScrollListeners()
        recyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                // 快速退出：无更多数据、正在加载或非向下滚动
                if (!hasMoreData || isLoading || searchJob?.isActive == true || dy <= 0) return

                val layoutManager = rv.layoutManager as? LinearLayoutManager ?: return
                val totalItemCount = layoutManager.itemCount
                val lastVisibleItem = layoutManager.findLastVisibleItemPosition()

                // 预加载阈值：距离底部5个item时触发
                if (lastVisibleItem >= totalItemCount - 5) {
                    Logger.d("触发加载更多：当前位置${lastVisibleItem}，总数${totalItemCount}")

                    page++
                    loadDataInside { success, hasMore ->
                        if (!success) {
                            Logger.d("加载更多失败：回退页码")
                            page--
                        }
                        hasMoreData = hasMore
                    }
                }
            }
        })
    }

    // ================================
    // 列表操作辅助函数
    // ================================

    /**
     * 添加单个数据项到列表末尾
     * @param item 要添加的数据项
     */
    protected fun addItem(item: T) {
        baseAdapter?.submitItems(listOf(item))
    }

    /**
     * 添加多个数据项到列表末尾
     * @param items 要添加的数据项列表
     */
    protected fun addItems(items: List<T>) {
        baseAdapter?.submitItems(items)
    }


    /**
     * 移除指定数据项
     * @param item 要移除的数据项
     * @return 是否移除成功
     */
    protected fun removeItem(item: T): Boolean {
        val boolean = baseAdapter?.removeItem(item) ?: false
        if (getItemCount() == 0) {
            statusPage.showEmpty()
        }
        return boolean
    }

    /**
     * 移除指定位置的数据项
     * @param index 要移除的位置
     * @return 被移除的数据项，如果位置无效则返回null
     */
    protected fun removeItemAt(index: Int): T? {
        val item = baseAdapter?.index(index)
        baseAdapter?.removeItem(index)
        if (getItemCount() == 0) {
            statusPage.showEmpty()
        }
        return item
    }

    /**
     * 更新指定位置的数据项
     * @param index 要更新的位置
     * @param item 新的数据项
     * @return 是否更新成功
     */
    protected fun updateItem(index: Int, item: T): Boolean {
        return baseAdapter?.updateItem(index, item) ?: false
    }

    /**
     * 清空所有数据
     */
    protected fun clearItems() {
        baseAdapter?.replaceItems(listOf())
        statusPage.showEmpty()
        Logger.d("清空所有数据项")
    }

    /**
     * 获取数据项数量
     * @return 当前数据项总数
     */
    protected fun getItemCount(): Int = baseAdapter?.itemCount ?: 0

    /**
     * 获取指定位置的数据项
     * @param index 位置索引
     * @return 数据项，如果位置无效则返回null
     */
    protected fun getItem(index: Int): T? {
        return baseAdapter?.index(index)
    }

    /**
     * Fragment暂停时保存滚动位置
     */
    override fun onPause() {
        super.onPause()
        recyclerViewState = statusPage.contentView?.layoutManager?.onSaveInstanceState()
    }

    /**
     * 恢复滚动位置
     */
    private fun restoreScrollPosition() {
        val state = recyclerViewState ?: return
        recyclerViewState = null
        statusPage.contentView?.layoutManager?.onRestoreInstanceState(state)
    }
}
