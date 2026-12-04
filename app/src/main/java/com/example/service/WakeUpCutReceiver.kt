package com.example.service

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.example.data.OperatingMode
import com.example.data.PureStopPreferences
import com.example.detector.BackgroundWakeUpDetector
import com.example.detector.WakeUpIds
import com.example.engine.RootExecutor
import com.example.model.WakeUpPathType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Handles the "Cut this path" button of the wake-up notification. */
class WakeUpCutReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_CUT_WAKEUP_PATH) return

        val pkg = intent.getStringExtra(EXTRA_PACKAGE) ?: return
        val component = intent.getStringExtra(EXTRA_COMPONENT) ?: return
        val eventId = intent.getStringExtra(EXTRA_EVENT_ID) ?: ""
        val appName = intent.getStringExtra(EXTRA_APP_NAME) ?: pkg
        val hostingType = intent.getStringExtra(EXTRA_HOSTING_TYPE).orEmpty()
        val pathType = try {
            WakeUpPathType.valueOf(intent.getStringExtra(EXTRA_PATH_TYPE) ?: "")
        } catch (e: Exception) {
            WakeUpPathType.SERVICE_BACKGROUND
        }

        val appContext = context.applicationContext
        val preferences = PureStopPreferences(appContext)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        nm?.cancel(5000 + (pkg.hashCode() and 0x7FFF))

        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val simpleComp = component.substringAfterLast('.')
                if (preferences.mode != OperatingMode.ROOT) {
                    toast(appContext, "Root is needed to cut $simpleComp")
                    return@launch
                }

                val kind = if (hostingType.isNotBlank()) WakeUpIds.kindOfHosting(hostingType) else WakeUpIds.kindFor(pathType)
                val shellComponent = WakeUpIds.shellComponent(pkg, component)
                RootExecutor.setComponentEnabled(shellComponent, enabled = false)

                preferences.togglePathCut(pkg, WakeUpIds.idFor(pkg, kind, component), true)
                preferences.markDetectedWakeUpEventCut(eventId)
                BackgroundWakeUpDetector.reload(preferences)

                RootExecutor.executeCommand("am force-stop $pkg")
                toast(appContext, "Cut $simpleComp and stopped $appName")
            } finally {
                pending.finish()
            }
        }
    }

    private fun toast(context: Context, text: String) {
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
        }
    }

    companion object {
        const val ACTION_CUT_WAKEUP_PATH = "com.example.action.CUT_WAKEUP_PATH"
        const val EXTRA_PACKAGE = "extra_package"
        const val EXTRA_COMPONENT = "extra_component"
        const val EXTRA_EVENT_ID = "extra_event_id"
        const val EXTRA_APP_NAME = "extra_app_name"
        const val EXTRA_PATH_TYPE = "extra_path_type"
        const val EXTRA_HOSTING_TYPE = "extra_hosting_type"
    }
}
