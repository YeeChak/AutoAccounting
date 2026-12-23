package net.ankio.auto.ui.fragment.components

import android.content.Context
import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import net.ankio.auto.databinding.SheetEzBalancesBinding
import net.ankio.auto.databinding.RowEzBalanceBinding
import net.ankio.auto.http.api.AssetsAPI
import net.ankio.auto.ui.adapter.LocalAssetOrder
import net.ankio.auto.ui.utils.setAccountIcon
import org.ezbook.server.db.model.AssetsModel
import java.text.DecimalFormat
import java.util.Currency
import android.text.InputType
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import kotlinx.coroutines.*
import net.ankio.auto.R
import net.ankio.auto.adapter.ezbookkeeping.*
import net.ankio.auto.utils.PrefManager
import java.math.BigDecimal

internal class EzBalanceDialog(private val context: Context, private val manage: () -> Unit) {
    private val client = EzBookkeepingClient()
    private val config = EzBookkeepingConfig(PrefManager.ezBookkeepingUrl, PrefManager.ezBookkeepingToken)
    private val scope = MainScope()
    private val padding = (context.resources.displayMetrics.density * 20).toInt()
    private val inflater = LayoutInflater.from(context)
    private val sheet = SheetEzBalancesBinding.inflate(inflater)
    private val rows = sheet.rows
    private val dialog = BottomSheetDialog(context)
    private val number = DecimalFormat("#,##0.00")

    fun show() {
        dialog.setContentView(sheet.root)
        sheet.root.layoutParams.height = (context.resources.displayMetrics.heightPixels * 0.87).toInt()
        dialog.behavior.skipCollapsed = true
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dialog.setOnDismissListener { scope.cancel() }
        sheet.manage.visibility = if (PrefManager.featureAssetManage) View.VISIBLE else View.GONE
        sheet.manage.setOnClickListener {
            dialog.dismiss()
            manage()
        }
        sheet.refresh.setOnClickListener { load() }
        sheet.close.setOnClickListener { dialog.dismiss() }
        dialog.show()
        load()
    }

    private fun message(label: String) {
        rows.addView(TextView(context).apply {
            text = label
            textSize = 14f
            setTextColor(context.getColor(R.color.aa_secondary))
            setPadding(padding / 4, padding, padding / 4, padding / 2)
        })
    }

    private fun money(value: Long) = BigDecimal.valueOf(value, 2).toPlainString()

    private fun summary(code: String, group: List<EzBalance>) {
        val assets = group.filterNot { it.liability }.sumOf { BigDecimal.valueOf(it.raw, 2) }
        val debt = group.filter { it.liability }.sumOf { BigDecimal.valueOf(it.displayed, 2) }
        val symbol = if (code == "CNY") "¥" else runCatching { Currency.getInstance(code).symbol }.getOrDefault(code)
        fun label(text: String, size: Float, strong: Boolean = false) = TextView(context).apply {
            this.text = text
            textSize = size
            setTextColor(Color.WHITE)
            alpha = if (strong) 1f else 0.8f
            if (strong) typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            fontFeatureSettings = "tnum"
        }
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.aa_hero)
            setPadding(padding, padding, padding, padding)
            addView(label(context.getString(R.string.ezb_bal_net, code), 13f))
            addView(label("$symbol ${number.format(assets - debt)}", 29f, true))
        }
        val pair = LinearLayout(context).apply { setPadding(0, padding, 0, 0) }
        fun metric(title: Int, value: BigDecimal) {
            pair.addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(label(context.getString(title), 12f))
                addView(label(number.format(value), 16f, true))
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        metric(R.string.ezb_bal_assets, assets)
        metric(R.string.ezb_bal_liabilities, debt)
        card.addView(pair)
        rows.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = padding / 2 })
    }

    private fun render(items: List<EzBalance>, local: List<AssetsModel>) {
        rows.removeAllViews()
        if (items.isEmpty()) return message(context.getString(R.string.ezb_bal_empty))
        val order = LocalAssetOrder()
        val sorted = order.load(local, persist = false)
        val byId = sorted.mapNotNull { asset ->
            EzBookkeepingSyncManager.assetKey(asset)?.let { it to asset }
        }.toMap()
        val accounts = items.inLocalOrder(byId.keys.toList())
        accounts.groupBy { it.account.currency }.forEach { (currency, group) -> summary(currency, group) }
        message(context.getString(R.string.ezb_bal_accounts, accounts.size))
        accounts.forEachIndexed { index, item ->
            val account = item.account
            val asset = byId[account.id]
            val row = RowEzBalanceBinding.inflate(inflater, rows, false)
            row.name.text = account.displayName
            row.icon.setAccountIcon(account.displayName, asset?.icon)
            row.detail.text = listOfNotNull(
                account.currency,
                if (item.liability) context.getString(R.string.ezb_bal_owed_label) else null,
                if (asset != null && order.pinned(asset)) context.getString(R.string.ezb_bal_pinned) else null
            ).joinToString("  ·  ")
            row.amount.text = number.format(BigDecimal.valueOf(item.displayed, 2))
            if (item.liability) row.amount.setTextColor(context.getColor(R.color.aa_warm))
            row.root.setOnClickListener { edit(item) }
            rows.addView(row.root)
            item.cycle?.let { cycle ->
                val strip = LinearLayout(context).apply {
                    setPadding(padding, 0, padding, padding / 2)
                    setOnClickListener { edit(item) }
                }
                fun column(date: String, title: Int, amount: String) {
                    val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
                    column.addView(TextView(context).apply {
                        textSize = 12f
                        text = context.getString(title, date.takeLast(5).replace('-', '/'))
                    })
                    column.addView(TextView(context).apply {
                        textSize = 16f
                        text = number.format(BigDecimal.valueOf(amount.toLong(), 2))
                        setTextColor(row.name.currentTextColor)
                    })
                    strip.addView(column, LinearLayout.LayoutParams(0, -2, 1f))
                }
                column(cycle.due, R.string.ezb_cycle_billed, cycle.billed)
                column(cycle.nextDue, R.string.ezb_cycle_next, cycle.unbilled)
                rows.addView(strip)
            }
            if (index < accounts.lastIndex) {
                rows.addView(View(context).apply { setBackgroundColor(context.getColor(R.color.aa_line)) },
                    LinearLayout.LayoutParams(-1, 1).apply { marginStart = padding * 3 })
            }
        }
    }

    private fun load(request: EzTransactionCreateRequest? = null) {
        rows.removeAllViews()
        message(context.getString(R.string.ezb_bal_loading))
        val refresh = sheet.refresh
        refresh.isEnabled = false
        scope.launch {
            try {
                if (request != null) {
                    try {
                        withContext(Dispatchers.IO) { client.addTransaction(config, request) }
                        Toast.makeText(context, R.string.ezb_bal_saved, Toast.LENGTH_SHORT).show()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        val message = when ((e as? EzBookkeepingException.ApiError)?.httpCode) {
                            404 -> R.string.ezb_bal_upgrade
                            409 -> R.string.ezb_bal_changed
                            else -> R.string.ezb_bal_check
                        }
                        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                    }
                }
                render(withContext(Dispatchers.IO) { EzBalance.from(client.listAccounts(config)) }, AssetsAPI.list())
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                rows.removeAllViews()
                message(context.getString(R.string.ezb_bal_read_failed))
            } finally {
                refresh.isEnabled = true
            }
        }
    }

    private fun edit(item: EzBalance) {
        val input = TextInputEditText(context).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED or
                InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText(money(item.displayed))
            setSelectAllOnFocus(true)
        }
        val field = TextInputLayout(context).apply {
            hint = context.getString(if (item.liability) R.string.ezb_bal_owed else R.string.ezb_bal_actual,
                item.account.currency)
            addView(input)
        }
        field.helperText = context.getString(R.string.ezb_bal_current, money(item.displayed))
        input.doAfterTextChanged {
            val delta = runCatching { item.delta(it.toString().trim()) }.getOrNull()
            field.error = null
            field.helperText = if (delta == null || delta == 0L) {
                context.getString(R.string.ezb_bal_current, money(item.displayed))
            } else {
                val change = if (item.liability) -delta else delta
                val sign = if (change > 0) "+" else ""
                context.getString(R.string.ezb_bal_diff, money(item.displayed), sign + money(change))
            }
        }
        val post = MaterialCheckBox(context).apply { setText(R.string.ezb_bal_post) }
        val form = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding, padding, 0)
            addView(field)
            addView(post)
        }
        val editor = MaterialAlertDialogBuilder(context).setTitle(item.account.displayName)
            .setView(form).setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.ezb_bal_adjust, null).show()
        val confirm = editor.getButton(AlertDialog.BUTTON_POSITIVE)
        confirm.setOnClickListener {
            val delta = runCatching { item.delta(input.text.toString().trim()) }.getOrNull()
            if (delta == null || delta == 0L) {
                field.error = context.getString(if (delta == null) R.string.ezb_bal_invalid else R.string.ezb_bal_unchanged)
                return@setOnClickListener
            }
            val note = context.getString(R.string.ezb_bal_adjust)
            if (!post.isChecked) {
                editor.dismiss()
                load(item.request(delta, null, note))
                return@setOnClickListener
            }
            confirm.isEnabled = false
            input.isEnabled = false
            post.isEnabled = false
            scope.launch {
                try {
                    val categories = withContext(Dispatchers.IO) {
                        EzBookkeepingMapper.flattenCategories(client.listCategories(config))
                            .filter { it.type == if (delta > 0) CAT_TYPE_INCOME else CAT_TYPE_EXPENSE }
                    }
                    if (!editor.isShowing) return@launch
                    if (categories.isEmpty()) {
                        field.error = context.getString(R.string.ezb_bal_no_category)
                        return@launch
                    }
                    val title = if (delta > 0) R.string.ezb_bal_income else R.string.ezb_bal_expense
                    MaterialAlertDialogBuilder(context)
                        .setTitle(context.getString(title, money(Math.abs(delta))))
                        .setItems(categories.map { "${it.parentName} / ${it.name}" }.toTypedArray()) { _, index ->
                            editor.dismiss()
                            load(item.request(delta, categories[index], note))
                        }.show()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    field.error = context.getString(R.string.ezb_bal_no_category)
                } finally {
                    confirm.isEnabled = true
                    input.isEnabled = true
                    post.isEnabled = true
                }
            }
        }
    }
}
