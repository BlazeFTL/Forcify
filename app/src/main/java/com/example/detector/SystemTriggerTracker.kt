package com.example.detector

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.PowerManager
import androidx.core.content.ContextCompat
import java.util.concurrent.ConcurrentHashMap

data class SystemTrigger(val label: String, val timestamp: Long)

/**
 * Remembers the last few things that happened on the phone: Wi-Fi or mobile data connecting,
 * charger plugged in, battery low, screen unlock. When Android starts a monitored app,
 * the wake-up detector looks here to say "started 2 s after the charger was plugged in".
 */
object SystemTriggerTracker {

    private const val KEEP = 40
    private val recent = ArrayList<SystemTrigger>()

    private var receiver: BroadcastReceiver? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private val networkTypes = ConcurrentHashMap<Network, String>()
    private var registeredAt = 0L

    @Synchronized
    fun record(label: String, at: Long = System.currentTimeMillis()) {
        // Collapse duplicates that arrive within a second, e.g. several callbacks for one connect.
        val last = recent.lastOrNull()
        if (last != null && last.label == label && at - last.timestamp < 1_000L) return
        recent.add(SystemTrigger(label, at))
        if (recent.size > KEEP) recent.removeAt(0)
    }

    /** The newest trigger that happened up to [windowMs] before [eventTime], or null. */
    @Synchronized
    fun lastBefore(eventTime: Long, windowMs: Long = 20_000L): SystemTrigger? {
        var best: SystemTrigger? = null
        for (t in recent) {
            if (t.timestamp <= eventTime + 500L && eventTime - t.timestamp <= windowMs) {
                if (best == null || t.timestamp > best.timestamp) best = t
            }
        }
        return best
    }

    @Synchronized
    fun register(context: Context) {
        if (receiver != null) return
        val app = context.applicationContext
        registeredAt = System.currentTimeMillis()

        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                val action = intent?.action ?: return
                when (action) {
                    Intent.ACTION_POWER_CONNECTED -> record("Charger plugged in")
                    Intent.ACTION_POWER_DISCONNECTED -> record("Charger unplugged")
                    Intent.ACTION_BATTERY_LOW -> record("Battery low")
                    Intent.ACTION_BATTERY_OKAY -> record("Battery recovered")
                    Intent.ACTION_SCREEN_ON -> record("Screen on")
                    Intent.ACTION_SCREEN_OFF -> record("Screen off")
                    Intent.ACTION_USER_PRESENT -> record("Phone unlocked")
                    Intent.ACTION_AIRPLANE_MODE_CHANGED -> record("Airplane mode changed")
                    PowerManager.ACTION_POWER_SAVE_MODE_CHANGED -> record("Battery saver changed")
                    PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED -> record("Doze mode changed")
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_BATTERY_LOW)
            addAction(Intent.ACTION_BATTERY_OKAY)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_AIRPLANE_MODE_CHANGED)
            addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            addAction(PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED)
        }
        try {
            ContextCompat.registerReceiver(app, r, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            receiver = r
        } catch (e: Exception) {
            // Restricted: network triggers below still work
        }

        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        if (cm != null) {
            try {
                val cb = object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        val label = typeOf(cm, network)
                        networkTypes[network] = label
                        // onAvailable fires for networks that already exist when we register. Skip those.
                        if (System.currentTimeMillis() - registeredAt > 2_500L) record("$label connected")
                    }

                    override fun onLost(network: Network) {
                        val label = networkTypes.remove(network) ?: "Network"
                        record("$label disconnected")
                    }
                }
                val request = NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .build()
                cm.registerNetworkCallback(request, cb)
                networkCallback = cb
            } catch (e: Exception) {
                // Permission or system limitation
            }
        }
    }

    @Synchronized
    fun unregister(context: Context) {
        val app = context.applicationContext
        receiver?.let { try { app.unregisterReceiver(it) } catch (e: Exception) { } }
        receiver = null
        networkCallback?.let {
            try {
                (app.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager)?.unregisterNetworkCallback(it)
            } catch (e: Exception) { }
        }
        networkCallback = null
        networkTypes.clear()
    }

    private fun typeOf(cm: ConnectivityManager, network: Network): String {
        val caps = try { cm.getNetworkCapabilities(network) } catch (e: Exception) { null }
        return when {
            caps == null -> "Network"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile data"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
            else -> "Network"
        }
    }
}
