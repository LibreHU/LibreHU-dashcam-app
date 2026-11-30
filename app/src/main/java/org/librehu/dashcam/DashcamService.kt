package org.librehu.dashcam

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import org.librehu.dashcam.gps.TrackLogger
import org.librehu.dashcam.record.Camera2Recorder
import org.librehu.dashcam.record.Recorder
import org.librehu.dashcam.record.RecorderListener
import org.librehu.dashcam.record.UvcRecorder
import org.librehu.dashcam.storage.SegmentStore
import org.librehu.dashcam.uvc.UvcCameras
import java.io.File

/** What the screens show. */
data class DashcamState(
    val recording: Boolean = false,
    val file: String? = null,
    val segmentSince: Long = 0L,
    val error: String? = null,
    val protectedNow: Boolean = false,
)

/**
 * Foreground service that records in a loop: picks the recorder for the chosen camera, keeps free space by deleting
 * the oldest loop segments, writes the GPS track next to each segment, and protects segments on request
 * ([ACTION_PROTECT]: the previous segment and the current one are moved to `Protected/`).
 */
class DashcamService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var settings: Settings
    private var store: SegmentStore? = null
    private var recorder: Recorder? = null
    private var track: TrackLogger? = null
    private var previous: File? = null
    private var protectCurrent = false
    private var location: Location? = null
    private var screenReceiver: BroadcastReceiver? = null

    private val locationListener =
        object : LocationListener {
            override fun onLocationChanged(l: Location) {
                location = l
            }

            @Deprecated("Deprecated in API 29")
            override fun onStatusChanged(
                provider: String?,
                status: Int,
                extras: Bundle?,
            ) = Unit

            override fun onProviderEnabled(provider: String) = Unit

            override fun onProviderDisabled(provider: String) = Unit
        }

    private val ticker =
        object : Runnable {
            override fun run() {
                track?.tick(location)
                main.postDelayed(this, 1000)
            }
        }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        settings = Settings(this)
        val filter =
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SHUTDOWN)
            }
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(
                    c: Context,
                    i: Intent,
                ) {
                    when (i.action) {
                        Intent.ACTION_SCREEN_OFF -> if (!settings.recordScreenOff) stopRecorder()
                        Intent.ACTION_SCREEN_ON -> if (recorder == null && wanted) startRecorder()
                        Intent.ACTION_SHUTDOWN -> stopRecorder()
                    }
                }
            }
        screenReceiver = receiver
        ContextCompat.registerReceiver(this, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        goForeground()
        when (intent?.action ?: ACTION_START) {
            ACTION_START -> {
                wanted = true
                if (recorder == null) startRecorder()
            }
            ACTION_STOP -> {
                wanted = false
                stopRecorder()
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            ACTION_PROTECT -> protect()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        stopRecorder()
        screenReceiver?.let { runCatching { unregisterReceiver(it) } }
        super.onDestroy()
    }

    private fun goForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.app_name), NotificationManager.IMPORTANCE_LOW))
        val open =
            PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val protect =
            PendingIntent.getService(
                this,
                1,
                Intent(this, DashcamService::class.java).setAction(ACTION_PROTECT),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        val n =
            Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_rec)
                .setContentTitle(getString(R.string.notif_recording))
                .setContentIntent(open)
                .setOngoing(true)
                .addAction(Notification.Action.Builder(null, getString(R.string.protect), protect).build())
                .build()
        var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
        if (hasLocation()) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        ServiceCompat.startForeground(this, NOTIF_ID, n, type)
    }

    private fun hasLocation() = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    private fun startRecorder() {
        val cam = settings.camera
        if (cam.isEmpty()) {
            state.value = DashcamState(error = getString(R.string.error_no_camera))
            return
        }
        val s = SegmentStore(this, settings.volume)
        store = s
        val segmentMs = settings.segmentMinutes * 60_000L
        val listener =
            object : RecorderListener {
                override fun newFile(extension: String): File {
                    s.enforce(settings.keepFreeMb * 1024L * 1024L, null)
                    return s.newSegment(extension)
                }

                override fun segmentStarted(file: File) =
                    main.post {
                        track = if (settings.gps) runCatching { TrackLogger(file) }.getOrNull() else null
                        state.value = DashcamState(recording = true, file = file.name, segmentSince = System.currentTimeMillis())
                    }.let { }

                override fun segmentClosed(file: File) =
                    main.post {
                        track?.close()
                        track = null
                        if (protectCurrent) {
                            s.protect(file)
                            protectCurrent = false
                        }
                        previous = file
                    }.let { }

                override fun preview(jpeg: ByteArray) {
                    LivePreview.jpeg.value = jpeg
                }

                override fun error(message: String) =
                    main.post {
                        Log.w(TAG, message)
                        state.value = state.value.copy(recording = false, error = message)
                    }.let { }
            }
        val r: Recorder =
            if (cam.startsWith(UvcCameras.PREFIX)) {
                val dev = UvcCameras.resolve(cam)
                if (dev == null) {
                    state.value = DashcamState(error = getString(R.string.error_camera_missing, cam))
                    return
                }
                UvcRecorder(dev, settings.width, settings.height, segmentMs, listener)
            } else {
                Camera2Recorder(this, cam, settings.width, settings.height, segmentMs, listener)
            }
        recorder = r
        r.start()
        if (settings.gps && hasLocation()) {
            runCatching {
                getSystemService(LocationManager::class.java)
                    .requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, locationListener, Looper.getMainLooper())
            }
        }
        main.removeCallbacks(ticker)
        main.postDelayed(ticker, 1000)
    }

    private fun stopRecorder() {
        val r = recorder ?: return
        recorder = null
        r.stop()
        main.removeCallbacks(ticker)
        runCatching { getSystemService(LocationManager::class.java).removeUpdates(locationListener) }
        main.post {
            track?.close()
            track = null
            state.value = state.value.copy(recording = false)
        }
        LivePreview.jpeg.value = null
    }

    private fun protect() {
        val s = store ?: return
        previous?.let { s.protect(it) }
        protectCurrent = true
        state.value = state.value.copy(protectedNow = true)
        main.postDelayed({ state.value = state.value.copy(protectedNow = false) }, 3000)
    }

    companion object {
        private const val TAG = "Dashcam"
        private const val CHANNEL = "dashcam"
        private const val NOTIF_ID = 1
        const val ACTION_START = "org.librehu.dashcam.action.START"
        const val ACTION_STOP = "org.librehu.dashcam.action.STOP"
        const val ACTION_PROTECT = "org.librehu.dashcam.action.PROTECT"

        val state = MutableStateFlow(DashcamState())

        @Volatile
        var wanted = false

        fun send(
            context: Context,
            action: String,
        ) {
            ContextCompat.startForegroundService(context, Intent(context, DashcamService::class.java).setAction(action))
        }
    }
}
