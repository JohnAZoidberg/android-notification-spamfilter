package app.notifblock

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast

class RuleEditorActivity : Activity() {

    private var ruleId = -1L
    private var existingEnabled = true
    private var selectedPackages = mutableListOf<String>()

    private lateinit var nameEdit: EditText
    private lateinit var modeSpinner: Spinner
    private lateinit var appsSummary: TextView
    private lateinit var combinatorSpinner: Spinner
    private lateinit var conditionsBox: LinearLayout
    private val conditionRows = mutableListOf<ConditionRow>()

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        actionBar?.hide()

        val existing = intent.getLongExtra(EXTRA_RULE_ID, -1L)
            .let { id -> RuleStore.load(this).find { it.id == id } }
        ruleId = existing?.id ?: -1L
        existingEnabled = existing?.enabled ?: true

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }

        root.addView(TextView(this).apply {
            text = getString(R.string.editor_title)
            textSize = 24f
            typeface = Typeface.DEFAULT_BOLD
        })

        nameEdit = EditText(this).apply {
            hint = getString(R.string.hint_rule_name)
            setText(existing?.name ?: "")
        }
        root.addView(nameEdit)

        root.addView(labeledRow(getString(R.string.label_mode)) {
            modeSpinner = spinner(
                listOf(getString(R.string.mode_dry_run), getString(R.string.mode_block)),
                if (existing?.mode == RuleMode.BLOCK) 1 else 0
            )
            modeSpinner
        })

        selectedPackages = (existing?.packages
            ?: listOfNotNull(intent.getStringExtra(EXTRA_PREFILL_PKG))).toMutableList()
        root.addView(labeledRow(getString(R.string.label_apps)) {
            appsSummary = TextView(this).apply { textSize = 15f }
            appsSummary
        })
        root.addView(Button(this).apply {
            text = getString(R.string.btn_choose_apps)
            setOnClickListener { showAppPicker() }
        })
        updateAppsSummary()

        root.addView(labeledRow(getString(R.string.label_match)) {
            combinatorSpinner = spinner(
                listOf(getString(R.string.match_all), getString(R.string.match_any)),
                if (existing?.combinator == Combinator.ANY) 1 else 0
            )
            combinatorSpinner
        })

        conditionsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(conditionsBox)
        val initialConditions = existing?.conditions
            ?: intent.getStringExtra(EXTRA_PREFILL_TITLE)?.let {
                listOf(Condition(Field.TITLE, Matcher.CONTAINS, it))
            } ?: emptyList()
        initialConditions.forEach { addConditionRow(it) }

        root.addView(Button(this).apply {
            text = getString(R.string.btn_add_condition)
            setOnClickListener { addConditionRow(null) }
        })

        root.addView(Button(this).apply {
            text = getString(R.string.btn_save)
            setOnClickListener { save() }
        })
        if (existing != null) {
            root.addView(Button(this).apply {
                text = getString(R.string.btn_delete)
                setOnClickListener {
                    RuleStore.delete(this@RuleEditorActivity, ruleId)
                    finish()
                }
            })
        }

        setContentView(ScrollView(this).apply { addView(root) })
    }

    private fun labeledRow(label: String, makeWidget: () -> android.view.View): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(TextView(this@RuleEditorActivity).apply {
                text = label
                textSize = 15f
                setPadding(0, 0, dp(12), 0)
            })
            addView(makeWidget())
        }

    private fun spinner(items: List<String>, selected: Int) = Spinner(this).apply {
        adapter = ArrayAdapter(this@RuleEditorActivity, android.R.layout.simple_spinner_dropdown_item, items)
        setSelection(selected)
    }

    private fun updateAppsSummary() {
        appsSummary.text = if (selectedPackages.isEmpty()) getString(R.string.apps_all)
        else selectedPackages.joinToString(", ") { pkg ->
            try {
                packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
            } catch (_: Exception) {
                pkg
            }
        }
    }

    private fun showAppPicker() {
        // Launchable apps plus whatever the rule already references (which may
        // include non-launchable or since-uninstalled packages).
        val launchable = packageManager.getInstalledApplications(0)
            .filter { packageManager.getLaunchIntentForPackage(it.packageName) != null }
            .map { it.packageName to packageManager.getApplicationLabel(it).toString() }
        val all = (launchable + selectedPackages.filter { p -> launchable.none { it.first == p } }
            .map { it to it })
            .sortedBy { it.second.lowercase() }
        val labels = all.map { it.second }.toTypedArray()
        val checked = all.map { it.first in selectedPackages }.toBooleanArray()
        AlertDialog.Builder(this)
            .setTitle(R.string.label_apps)
            .setMultiChoiceItems(labels, checked) { _, which, isChecked -> checked[which] = isChecked }
            .setPositiveButton(android.R.string.ok) { _, _ ->
                selectedPackages = all.filterIndexed { i, _ -> checked[i] }
                    .map { it.first }.toMutableList()
                updateAppsSummary()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun addConditionRow(condition: Condition?) {
        val row = ConditionRow(condition)
        conditionRows.add(row)
        conditionsBox.addView(row.view)
    }

    private fun save() {
        val name = nameEdit.text.toString().trim()
        if (name.isEmpty()) {
            Toast.makeText(this, getString(R.string.hint_rule_name) + "?", Toast.LENGTH_SHORT).show()
            return
        }
        val conditions = conditionRows.filter { it.view.parent != null }.map { it.toCondition() }
        for (c in conditions) {
            if (c.pattern.isEmpty()) {
                Toast.makeText(this, getString(R.string.hint_pattern) + "?", Toast.LENGTH_SHORT).show()
                return
            }
            if (!Condition.isValidPattern(c.matcher, c.pattern)) {
                Toast.makeText(this, "Invalid regex: ${c.pattern}", Toast.LENGTH_LONG).show()
                return
            }
        }
        if (conditions.isEmpty() && selectedPackages.isEmpty()) {
            Toast.makeText(this, "Add a condition or scope the rule to apps", Toast.LENGTH_LONG).show()
            return
        }
        val rule = Rule(
            id = if (ruleId == -1L) RuleStore.nextId(this) else ruleId,
            name = name,
            enabled = existingEnabled,
            mode = if (modeSpinner.selectedItemPosition == 1) RuleMode.BLOCK else RuleMode.LOG_ONLY,
            packages = selectedPackages.toList(),
            combinator = if (combinatorSpinner.selectedItemPosition == 1) Combinator.ANY else Combinator.ALL,
            conditions = conditions,
        )
        RuleStore.upsert(this, rule)
        finish()
    }

    /** One editable condition: field/matcher spinners, pattern, not/case, remove. */
    private inner class ConditionRow(initial: Condition?) {
        private val fieldSpinner = spinner(
            listOf("Title", "Text", "Channel", "Package", "Any text"),
            initial?.field?.ordinal ?: 0
        )
        private val matcherSpinner = spinner(
            listOf("contains", "equals", "starts with", "regex"),
            initial?.matcher?.ordinal ?: 0
        )
        private val patternEdit = EditText(this@RuleEditorActivity).apply {
            hint = getString(R.string.hint_pattern)
            setText(initial?.pattern ?: "")
        }
        private val notCheck = CheckBox(this@RuleEditorActivity).apply {
            text = getString(R.string.check_not)
            isChecked = initial?.negate ?: false
        }
        private val caseCheck = CheckBox(this@RuleEditorActivity).apply {
            text = getString(R.string.check_case)
            isChecked = initial?.caseSensitive ?: false
        }

        val view: LinearLayout = LinearLayout(this@RuleEditorActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, dp(8))
            addView(LinearLayout(this@RuleEditorActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(fieldSpinner)
                addView(matcherSpinner)
            })
            addView(patternEdit)
            addView(LinearLayout(this@RuleEditorActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(notCheck)
                addView(caseCheck)
                addView(Button(this@RuleEditorActivity).apply {
                    text = "✕"
                    setOnClickListener { conditionsBox.removeView(view) }
                })
            })
        }

        fun toCondition() = Condition(
            field = Field.entries[fieldSpinner.selectedItemPosition],
            matcher = Matcher.entries[matcherSpinner.selectedItemPosition],
            pattern = patternEdit.text.toString(),
            caseSensitive = caseCheck.isChecked,
            negate = notCheck.isChecked,
        )
    }

    companion object {
        const val EXTRA_RULE_ID = "rule_id"
        const val EXTRA_PREFILL_PKG = "prefill_pkg"
        const val EXTRA_PREFILL_TITLE = "prefill_title"
    }
}
