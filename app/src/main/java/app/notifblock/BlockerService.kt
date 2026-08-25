package app.notifblock

import android.app.Notification
import android.content.pm.PackageManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log

class BlockerService : NotificationListenerService() {

    private val db by lazy { NotificationDb(this) }
    private val appLabels = HashMap<String, String>()

    // key → (content hash, history row id): reposts with unchanged content
    // (progress bars, media players) update the row instead of flooding it.
    private val lastSeen = HashMap<String, Pair<Int, Long>>()

    // Loop protection: apps that instantly repost a cancelled notification
    // would otherwise fight us forever (and fill the history doing it).
    private val cancelTimes = HashMap<String, ArrayDeque<Long>>()
    private val bannedUntil = HashMap<String, Long>()

    private var insertsSincePrune = 0

    override fun onListenerConnected() {
        prune()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val n = sbn.notification ?: return
        if (sbn.packageName == packageName) return
        // Group summaries carry no content of their own; the children are
        // what gets matched and logged.
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return

        val extras = n.extras
        fun str(key: String) = extras.getCharSequence(key)?.toString() ?: ""
        val data = NotificationData(
            packageName = sbn.packageName,
            title = str(Notification.EXTRA_TITLE),
            text = str(Notification.EXTRA_TEXT).ifEmpty { str(Notification.EXTRA_BIG_TEXT) },
            subText = str(Notification.EXTRA_SUB_TEXT),
            channelId = n.channelId ?: "",
        )

        val rule = RuleEngine.evaluate(RuleStore.load(this), data)
        val action = decideAction(sbn, rule)
        if (action == Action.BLOCKED) cancelNotification(sbn.key)
        else if (action == Action.SNOOZED) snoozeNotification(sbn.key, SNOOZE_MS)

        record(sbn, data, rule, action)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        lastSeen.remove(sbn.key)
    }

    private fun decideAction(sbn: StatusBarNotification, rule: Rule?): String {
        if (rule == null) return Action.NONE
        if (rule.mode == RuleMode.LOG_ONLY) return Action.LOGGED
        // Never cancel things whose loss could genuinely hurt.
        val category = sbn.notification.category
        if (category == Notification.CATEGORY_CALL || category == Notification.CATEGORY_ALARM) {
            Log.w(TAG, "rule '${rule.name}' matched a $category notification — not blocking")
            return Action.LOGGED
        }
        if (Prefs.paused(this)) return Action.LOGGED
        if (!allowCancel(sbn.key)) return Action.LOGGED
        return if (sbn.isClearable) Action.BLOCKED else Action.SNOOZED
    }

    /** False once a key gets cancelled >3 times in a minute (10 min ban). */
    private fun allowCancel(key: String): Boolean {
        val now = System.currentTimeMillis()
        bannedUntil[key]?.let {
            if (now < it) return false
            bannedUntil.remove(key)
        }
        val times = cancelTimes.getOrPut(key) { ArrayDeque() }
        while (times.isNotEmpty() && now - times.first() > 60_000) times.removeFirst()
        if (times.size >= 3) {
            Log.w(TAG, "LOOP_BAILOUT: $key reposts faster than we cancel, backing off 10min")
            bannedUntil[key] = now + 600_000
            times.clear()
            return false
        }
        times.addLast(now)
        return true
    }

    private fun record(sbn: StatusBarNotification, data: NotificationData, rule: Rule?, action: String) {
        val hash = (data.title + "\u0000" + data.text + "\u0000" + action).hashCode()
        lastSeen[sbn.key]?.let { (prevHash, rowId) ->
            if (prevHash == hash) {
                db.touch(rowId, sbn.postTime)
                return
            }
        }
        val rowId = db.insert(
            sbnKey = sbn.key,
            pkg = sbn.packageName,
            appLabel = appLabel(sbn.packageName),
            channelId = data.channelId,
            title = data.title,
            text = data.text,
            category = sbn.notification.category ?: "",
            postTime = sbn.postTime,
            ongoing = sbn.isOngoing,
            ruleId = rule?.id,
            ruleName = rule?.name,
            action = action,
        )
        if (lastSeen.size > 500) lastSeen.clear()
        lastSeen[sbn.key] = hash to rowId
        if (++insertsSincePrune >= 200) prune()
    }

    private fun prune() {
        insertsSincePrune = 0
        val days = Prefs.retentionDays(this)
        db.prune(System.currentTimeMillis() - days * 86_400_000L)
    }

    private fun appLabel(pkg: String): String = appLabels.getOrPut(pkg) {
        try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
        } catch (_: PackageManager.NameNotFoundException) {
            pkg
        }
    }

    companion object {
        private const val TAG = "NotifBlock"
        private const val SNOOZE_MS = 8 * 3600_000L
    }
}
