package com.example.ringo.call

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.ringo.RingoApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val app = context.applicationContext as? RingoApp ?: return
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                app.container.logger.info("BootReceiver", "Restoring alarms after $action")
                app.container.callScheduler.restoreAllAfterBootOrTimeChange()
                val prefs = app.container.repo.prefs.current()
                if (prefs.wakeWordEnabled) {
                    app.container.logger.info("BootReceiver", "Wake word enabled; prompting user to open app if mic FGS blocked on Android 14+")
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
