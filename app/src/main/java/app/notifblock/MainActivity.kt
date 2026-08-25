package app.notifblock

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView

class MainActivity : Activity() {

    private lateinit var serviceStatus: TextView
    private lateinit var counters: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        actionBar?.hide()

        fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(24), dp(24), dp(24))
        }

        root.addView(TextView(this).apply {
            text = getString(R.string.app_name)
            textSize = 28f
            typeface = Typeface.DEFAULT_BOLD
        })

        serviceStatus = TextView(this).apply {
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(12), 0, 0)
        }
        root.addView(serviceStatus)

        root.addView(Button(this).apply {
            text = getString(R.string.btn_open_listener_settings)
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            }
        })

        counters = TextView(this).apply {
            textSize = 15f
            setPadding(0, dp(12), 0, dp(12))
        }
        root.addView(counters)

        root.addView(Switch(this).apply {
            text = getString(R.string.pause_switch)
            isChecked = Prefs.paused(this@MainActivity)
            setOnCheckedChangeListener { _, checked -> Prefs.setPaused(this@MainActivity, checked) }
        })

        // Retention setting: fixed sensible choices beat a free-text field.
        val retentionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(8))
        }
        retentionRow.addView(TextView(this).apply {
            text = getString(R.string.retention_label)
            textSize = 15f
        })
        val retentionChoices = listOf(7, 14, 30, 90)
        retentionRow.addView(Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity, android.R.layout.simple_spinner_dropdown_item,
                retentionChoices.map { "$it days" })
            setSelection(retentionChoices.indexOf(Prefs.retentionDays(this@MainActivity)).coerceAtLeast(0))
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                    Prefs.setRetentionDays(this@MainActivity, retentionChoices[pos])
                }
                override fun onNothingSelected(p: AdapterView<*>?) {}
            }
        })
        root.addView(retentionRow)

        root.addView(Button(this).apply {
            text = getString(R.string.btn_rules)
            setOnClickListener { startActivity(Intent(this@MainActivity, RulesActivity::class.java)) }
        })
        root.addView(Button(this).apply {
            text = getString(R.string.btn_history)
            setOnClickListener { startActivity(Intent(this@MainActivity, HistoryActivity::class.java)) }
        })

        setContentView(ScrollView(this).apply { addView(root) })
    }

    override fun onResume() {
        super.onResume()
        serviceStatus.text = getString(
            if (listenerEnabled()) R.string.status_active else R.string.status_inactive
        )
        val db = NotificationDb(this)
        val midnight = System.currentTimeMillis() - (System.currentTimeMillis() % 86_400_000L)
        counters.text = "Blocked today: ${db.countBlockedSince(midnight)}\n" +
            "Blocked total: ${db.countBlocked()}\n" +
            "In quarantine (unreviewed): ${db.countQuarantine()}"
    }

    private fun listenerEnabled(): Boolean {
        val enabled = Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: ""
        return enabled.split(':').any { it.startsWith("$packageName/") }
    }
}
