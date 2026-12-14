package com.stuartpal

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Process

/** Figures out which app is in front, using Usage Access (no accessibility service needed). */
class ForegroundWatcher(private val ctx: Context) {
    private val usm = ctx.getSystemService(UsageStatsManager::class.java)
    private var last: String? = null
    private var first = true
    private val ignored = setOf(
        ctx.packageName,
        "com.android.systemui",
        "com.samsung.android.app.cocktailbarservice",
        "com.samsung.android.honeyboard"
    )

    fun current(): String? {
        val now = System.currentTimeMillis()
        val from = if (first) now - 60 * 60 * 1000L else now - 15_000L
        first = false
        val events = usm.queryEvents(from, now)
        val e = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            if (e.eventType == UsageEvents.Event.ACTIVITY_RESUMED && e.packageName !in ignored) {
                last = e.packageName
            }
        }
        return last
    }

    companion object {
        fun hasAccess(ctx: Context): Boolean {
            val ops = ctx.getSystemService(AppOpsManager::class.java)
            return ops.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName
            ) == AppOpsManager.MODE_ALLOWED
        }
    }
}
