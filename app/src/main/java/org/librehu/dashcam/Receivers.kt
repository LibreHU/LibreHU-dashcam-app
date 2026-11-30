package org.librehu.dashcam

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Starts recording when the head unit starts (setting « auto start », a camera chosen). */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val s = Settings(context)
        if (s.autoStart && s.camera.isNotEmpty()) DashcamService.send(context, DashcamService.ACTION_START)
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
