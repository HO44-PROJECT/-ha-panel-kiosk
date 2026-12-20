package fr.ho44.hapanel

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED && Prefs(context).isComplete) {
            context.startForegroundService(Intent(context, PanelService::class.java))
        }
    }
}
