package com.islamnotify.athkar.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.islamnotify.athkar.domain.model.ReminderKind
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

/** A reminder's alarm went off: post it and set the next one. */
@AndroidEntryPoint
class AthkarReminderReceiver : BroadcastReceiver() {

    @Inject
    lateinit var scheduler: AthkarReminderScheduler

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_REMINDER) return
        val kind = ReminderKind.entries.firstOrNull { it.name == intent.getStringExtra(EXTRA_KIND) } ?: return
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            try {
                scheduler.onReminderDue(kind)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_REMINDER = "com.islamnotify.athkar.action.REMINDER"
        const val EXTRA_KIND = "kind"
    }
}
