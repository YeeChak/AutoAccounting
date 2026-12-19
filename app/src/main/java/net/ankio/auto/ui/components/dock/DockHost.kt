package net.ankio.auto.ui.components.dock

import android.animation.Animator
import android.os.Bundle
import androidx.activity.addCallback
import androidx.core.view.get
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.lifecycle.Lifecycle
import androidx.navigation.NavController
import androidx.navigation.fragment.FragmentNavigator
import androidx.navigation.fragment.NavHostFragment
import net.ankio.auto.R
import net.ankio.auto.ui.activity.HomeActivity

/** Each visited tab owns its normal Navigation stack, including restoration of detail screens. */
class DockHost : NavHostFragment() {
    val tabId get() = requireArguments().getInt(TAB)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        navController.graph = navController.navInflater.inflate(R.navigation.nav_graph).apply {
            setStartDestination(tabId)
        }
    }

    fun isRoot(page: Fragment): Boolean =
        (navController.graph.findNode(tabId) as? FragmentNavigator.Destination)?.className == page.javaClass.name

    override fun onCreateAnimator(transit: Int, enter: Boolean, nextAnim: Int): Animator? =
        (activity as? HomeActivity)?.pageAnimator(this, enter)

    internal companion object {
        private const val TAB = "dock.tab"

        fun createFor(id: Int) = DockHost().apply {
            arguments = Bundle(1).apply { putInt(TAB, id) }
        }
    }
}

/** Create only visited tabs. FragmentManager restores the primary host and its visibility. */
internal class DockNavigation(
    activity: HomeActivity,
    private val bar: LiquidDock,
    private val setVisible: (Boolean) -> Unit
) {
    private val manager: FragmentManager = activity.supportFragmentManager
    private val home = bar.menu[0].itemId
    private val back = activity.onBackPressedDispatcher.addCallback(activity, enabled = false) {
        bar.selectedItemId = home
    }
    private val destination = NavController.OnDestinationChangedListener { controller, page, _ ->
        val root = controller.graph.startDestinationId
        val inTab = page.id == root
        setVisible(inTab)
        back.isEnabled = inTab && root != home
    }

    init {
        val restored = manager.primaryNavigationFragment as? DockHost
        if (restored == null) select(home) else connect(restored)
        bar.setOnItemReselectedListener { /* Keep scroll, selection and search. */ }
        bar.setOnItemSelectedListener { select(it.itemId) }
    }

    private fun select(id: Int): Boolean {
        if (manager.isStateSaved) return false
        val previous = manager.primaryNavigationFragment as? DockHost
        if (previous?.tabId == id) return true
        if (previous != null && previous.navController.currentDestination?.id != previous.tabId) return false
        val tag = "dock-$id"
        val target = manager.findFragmentByTag(tag) as? DockHost ?: DockHost.createFor(id)
        val transaction = manager.beginTransaction().setReorderingAllowed(true)
        if (previous != null) {
            previous.navController.removeOnDestinationChangedListener(destination)
            transaction.hide(previous).setMaxLifecycle(previous, Lifecycle.State.STARTED)
        }
        if (target.isAdded) transaction.show(target)
        else transaction.add(R.id.nav_host_fragment, target, tag)
        transaction.setMaxLifecycle(target, Lifecycle.State.RESUMED)
            .setPrimaryNavigationFragment(target)
            .commitNow()
        connect(target)
        return true
    }

    private fun connect(host: DockHost) {
        host.navController.addOnDestinationChangedListener(destination)
        bar.menu.findItem(host.tabId).isChecked = true
        bar.syncSelection()
    }
}
