package app.notifblock

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.Switch
import android.widget.TextView

class RulesActivity : Activity() {

    private lateinit var adapter: RuleAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        actionBar?.hide()

        fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        root.addView(TextView(this).apply {
            text = getString(R.string.rules_title)
            textSize = 24f
            typeface = Typeface.DEFAULT_BOLD
        })
        root.addView(Button(this).apply {
            text = getString(R.string.btn_add_rule)
            setOnClickListener {
                startActivity(Intent(this@RulesActivity, RuleEditorActivity::class.java))
            }
        })

        adapter = RuleAdapter()
        // Row clicks are handled per-row in getView: the enable Switch makes
        // rows focusable, which stops ListView from delivering item clicks.
        root.addView(ListView(this).apply {
            adapter = this@RulesActivity.adapter
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        adapter.reload()
    }

    private inner class RuleAdapter : BaseAdapter() {
        var rules: List<Rule> = emptyList()
        private var hits: Map<Long, Int> = emptyMap()

        fun reload() {
            rules = RuleStore.load(this@RulesActivity)
            hits = NotificationDb(this@RulesActivity).hitCounts()
            notifyDataSetChanged()
        }

        fun move(pos: Int, delta: Int) {
            val to = pos + delta
            if (to < 0 || to >= rules.size) return
            val list = rules.toMutableList()
            list[pos] = list[to].also { list[to] = list[pos] }
            RuleStore.save(this@RulesActivity, list)
            reload()
        }

        override fun getCount() = rules.size
        override fun getItem(pos: Int) = rules[pos]
        override fun getItemId(pos: Int) = rules[pos].id

        override fun getView(pos: Int, convertView: View?, parent: ViewGroup): View {
            val rule = rules[pos]
            fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
            val row = LinearLayout(this@RulesActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(8), 0, dp(8))
                setOnClickListener {
                    startActivity(
                        Intent(this@RulesActivity, RuleEditorActivity::class.java)
                            .putExtra(RuleEditorActivity.EXTRA_RULE_ID, rule.id)
                    )
                }
            }
            val texts = LinearLayout(this@RulesActivity).apply {
                orientation = LinearLayout.VERTICAL
            }
            texts.addView(TextView(this@RulesActivity).apply {
                text = rule.name
                textSize = 17f
                typeface = Typeface.DEFAULT_BOLD
            })
            val mode = getString(
                if (rule.mode == RuleMode.BLOCK) R.string.mode_block else R.string.mode_dry_run
            )
            val scope = if (rule.packages.isEmpty()) getString(R.string.apps_all)
                        else "${rule.packages.size} app(s)"
            texts.addView(TextView(this@RulesActivity).apply {
                text = "$mode · $scope · ${hits[rule.id] ?: 0} hits"
                textSize = 13f
            })
            row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            // Rule order is match priority (first match wins), so let rows
            // be moved up/down.
            fun arrow(label: String, delta: Int) = Button(this@RulesActivity).apply {
                text = label
                minWidth = 0
                minimumWidth = dp(44)
                setOnClickListener { move(pos, delta) }
            }
            row.addView(arrow("▲", -1))
            row.addView(arrow("▼", +1))
            row.addView(Switch(this@RulesActivity).apply {
                isChecked = rule.enabled
                setOnCheckedChangeListener { _, checked ->
                    if (checked != rule.enabled) {
                        RuleStore.upsert(this@RulesActivity, rule.copy(enabled = checked))
                        reload()
                    }
                }
            })
            return row
        }
    }
}
