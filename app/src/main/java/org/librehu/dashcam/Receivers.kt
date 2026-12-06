package org.librehu.dashcam

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import org.librehu.dashcam.car.CarLink

/** Starts recording when the head unit starts (setting « at start-up », at least one camera set up). */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val s = Settings(context)
        s.migrate()
        val start = if (intent.action == Intent.ACTION_BOOT_COMPLETED) s.autoStart else s.wanted
        if (start && s.cameras.any { it.enabled }) DashcamService.startFromBackground(context, DashcamService.ACTION_START)
    }
}

/**
 * Ignition from LibreHU-service (`org.librehu.action.ACC`, sent by name to this app, only accepted from a holder of
 * `org.librehu.permission.VEHICLE`): on → start recording (setting « with the ignition »), off → the service decides
 * (stop now, after a delay, or never).
 */
class AccReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        CarLink.handle(intent)
        val on = intent.getBooleanExtra("acc", false)
        val s = Settings(context)
        if (on) {
            if (s.startOnAcc && s.cameras.any { it.enabled }) DashcamService.startFromBackground(context, DashcamService.ACTION_ACC_ON)
        } else if (DashcamService.alive) {
            DashcamService.send(context, DashcamService.ACTION_ACC_OFF)
        }
    }
}

/**
 * `org.librehu.dashcam.action.PROTECT` from another app (LibreHU BtnRemap on a steering wheel key, a launcher
 * shortcut, adb): protects the current and previous segments while recording.
 */
class ProtectReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        if (DashcamService.state.value.recording) DashcamService.send(context, DashcamService.ACTION_PROTECT)
    }
}

/** Watchdog alarm: restarts the recording if Android stopped the service while it was wanted. */
class WatchdogReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val s = Settings(context)
        if (!s.wanted) return
        if (!DashcamService.alive || !DashcamService.state.value.recording) DashcamService.startFromBackground(context, DashcamService.ACTION_START)
        KeepAlive.scheduleWatchdog(context)
    }
}
