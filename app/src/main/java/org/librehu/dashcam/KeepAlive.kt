package org.librehu.dashcam

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.Toast
import org.librehu.dashcam.uvc.Root
import java.io.File
import java.util.concurrent.Executors

/**
 * Short messages on the screen, at most once every 8 s for the same text. [toast]: information, silenced by the
 * setting « toasts » ; [alert]: a fault the user must hear of (storage full, permission), always shown.
 */
object Notify {
    private val main = Handler(Looper.getMainLooper())
    private val last = HashMap<String, Long>()

    fun toast(
        context: Context,
        text: String,
    ) = show(context, text, force = false)

    fun alert(
        context: Context,
        res: Int,
        vararg args: Any,
    ) = show(context, context.getString(res, *args), force = true)

    private fun show(
        context: Context,
        text: String,
        force: Boolean,
    ) {
        val app = context.applicationContext
        if (!force && !Settings(app).toasts) return
        val now = SystemClock.elapsedRealtime()
        synchronized(last) {
            val t = last[text]
            if (t != null && now - t < 8_000) return
            last[text] = now
        }
        main.post { Toast.makeText(app, text, Toast.LENGTH_SHORT).show() }
    }

    fun toast(
        context: Context,
        res: Int,
        vararg args: Any,
    ) = toast(context, context.getString(res, *args))
}

/**
 * Keeps the recording alive: a watchdog alarm every few minutes restarts the service if Android stopped it while
 * recording was wanted, and with root the app is put on the battery-saving whitelist with every background right
 * (Doze, App Standby, background execution). On the stock Jancar ROM, QuickBootManager force-stops every app missing
 * from `/vendor/etc/qb_list.xml` when the screen goes off: [inQuickBootList] tells whether this app is listed (the
 * « QuickBoot whitelist » zip of LibreHU Apps adds it).
 */
object KeepAlive {
    private const val WATCHDOG_MS = 3 * 60_000L
    private val io = Executors.newSingleThreadExecutor()

    /** Root rights, run once per service start (in the background: `su` may ask the user). */
    fun applyRoot(context: Context) {
        val pkg = context.packageName
        io.execute {
            Root.run(
                "dumpsys deviceidle whitelist +$pkg; " +
                    "cmd appops set $pkg RUN_IN_BACKGROUND allow; " +
                    "cmd appops set $pkg RUN_ANY_IN_BACKGROUND allow; " +
                    "cmd appops set $pkg WAKE_LOCK allow; " +
                    "am set-standby-bucket $pkg active; " +
                    "am set-inactive $pkg false",
            )
        }
    }

    fun scheduleWatchdog(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + WATCHDOG_MS, watchdog(context))
    }

    fun cancelWatchdog(context: Context) {
        context.getSystemService(AlarmManager::class.java)?.cancel(watchdog(context))
    }

    private fun watchdog(context: Context): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            7,
            Intent(context, WatchdogReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    /** null: not a ROM with QuickBootManager's list; else whether this app is in it. */
    fun inQuickBootList(context: Context): Boolean? {
        val f = File("/vendor/etc/qb_list.xml")
        if (!f.exists()) return null
        val text = runCatching { f.readText() }.getOrNull() ?: return null
        return text.contains("\"${context.packageName}\"")
    }
}
