package app.notifblock

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.text.format.DateUtils
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.BaseAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.Spinner
import android.widget.TextView

class HistoryActivity : Activity() {

    private lateinit var adapter: HistoryAdapter
    private var blockedOnly = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        actionBar?.hide()

        fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        root.addView(TextView(this).apply {
            text = getString(R.string.history_title)
            textSize = 24f
            typeface = Typeface.DEFAULT_BOLD
        })

        root.addView(Spinner(this).apply {
            adapter = ArrayAdapter(
                this@HistoryActivity, android.R.layout.simple_spinner_dropdown_item,
                listOf(getString(R.string.filter_all), getString(R.string.filter_blocked))
            )
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                    blockedOnly = pos == 1
                    this@HistoryActivity.adapter.reload()
                }
                override fun onNothingSelected(p: AdapterView<*>?) {}
            }
        })

        adapter = HistoryAdapter()
        root.addView(ListView(this).apply {
            adapter = this@HistoryActivity.adapter
            setOnItemClickListener { _, _, pos, _ ->
                showEntryDialog(this@HistoryActivity.adapter.entries[pos])
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        adapter.reload()
    }

    private fun showEntryDialog(e: NotificationDb.Entry) {
        val blocked = e.action == Action.BLOCKED || e.action == Action.SNOOZED
        val details = buildString {
            append("${e.appLabel} (${e.pkg})\n")
            if (e.channelId.isNotEmpty()) append("Channel: ${e.channelId}\n")
            append("${e.title}\n${e.text}\n")
            append("Action: ${e.action}")
            e.ruleName?.let { append(" — rule \"$it\"") }
            when (e.reviewed) {
                Reviewed.DISMISSED -> append("\nReviewed: was spam")
                Reviewed.KEPT -> append("\nReviewed: not spam")
            }
        }
        // AlertDialog can't show a message and an item list at once, so the
        // actions go on the three dialog buttons.
        val dialog = AlertDialog.Builder(this)
            .setTitle(e.title.ifEmpty { e.appLabel })
            .setMessage(details)
            .setNeutralButton(R.string.action_make_rule) { _, _ ->
                startActivity(
                    Intent(this, RuleEditorActivity::class.java)
                        .putExtra(RuleEditorActivity.EXTRA_PREFILL_PKG, e.pkg)
                        .putExtra(RuleEditorActivity.EXTRA_PREFILL_TITLE, e.title)
                )
            }
        if (blocked) {
            dialog.setPositiveButton(R.string.action_not_spam) { _, _ -> notSpam(e) }
                .setNegativeButton(R.string.action_dismiss) { _, _ ->
                    NotificationDb(this).setReviewed(e.id, Reviewed.DISMISSED)
                    adapter.reload()
                }
        } else {
            dialog.setPositiveButton(android.R.string.ok, null)
        }
        dialog.show()
    }

    /** Mark kept, then offer to fix the rule that caught it. */
    private fun notSpam(e: NotificationDb.Entry) {
        NotificationDb(this).setReviewed(e.id, Reviewed.KEPT)
        adapter.reload()
        val ruleId = e.ruleId ?: return
        val rule = RuleStore.load(this).find { it.id == ruleId } ?: return
        AlertDialog.Builder(this)
            .setTitle("Rule \"${rule.name}\" caught this")
            .setItems(arrayOf("Edit rule", "Disable rule")) { _, which ->
                when (which) {
                    0 -> startActivity(
                        Intent(this, RuleEditorActivity::class.java)
                            .putExtra(RuleEditorActivity.EXTRA_RULE_ID, rule.id)
                    )
                    1 -> RuleStore.upsert(this, rule.copy(enabled = false))
                }
            }
            .setNegativeButton("Done", null)
            .show()
    }

    private inner class HistoryAdapter : BaseAdapter() {
        var entries: List<NotificationDb.Entry> = emptyList()

        fun reload() {
            entries = NotificationDb(this@HistoryActivity).list(blockedOnly)
            notifyDataSetChanged()
        }

        override fun getCount() = entries.size
        override fun getItem(pos: Int) = entries[pos]
        override fun getItemId(pos: Int) = entries[pos].id

        override fun getView(pos: Int, convertView: View?, parent: ViewGroup): View {
            val e = entries[pos]
            fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
            val box = LinearLayout(this@HistoryActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(6), 0, dp(6))
            }
            val badge = when (e.action) {
                Action.BLOCKED -> " · ⛔ blocked"
                Action.SNOOZED -> " · 💤 snoozed"
                Action.LOGGED -> " · 👁 dry-run"
                else -> ""
            }
            val time = DateUtils.getRelativeTimeSpanString(e.postTime)
            box.addView(TextView(this@HistoryActivity).apply {
                text = "${e.appLabel} · $time$badge" + (e.ruleName?.let { " [$it]" } ?: "")
                textSize = 12f
            })
            box.addView(TextView(this@HistoryActivity).apply {
                text = listOf(e.title, e.text).filter { it.isNotEmpty() }.joinToString(" — ")
                    .ifEmpty { "(no text)" }
                textSize = 15f
                maxLines = 2
            })
            return box
        }
    }
}
