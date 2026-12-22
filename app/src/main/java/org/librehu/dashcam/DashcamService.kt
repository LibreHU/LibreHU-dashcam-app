package org.librehu.dashcam

import android.Manifest
import android.app.ActivityManager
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
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import org.librehu.dashcam.car.CarLink
import org.librehu.dashcam.config.CameraConfig
import org.librehu.dashcam.config.OverlayConfig
import org.librehu.dashcam.config.OverlayKind
import org.librehu.dashcam.config.RecordMode
import org.librehu.dashcam.config.SpeedSource
import org.librehu.dashcam.gps.TrackLogger
import org.librehu.dashcam.motion.GForce
import org.librehu.dashcam.motion.LocationHub
import org.librehu.dashcam.overlay.OverlayData
import org.librehu.dashcam.overlay.OverlayValues
import org.librehu.dashcam.record.AudioHub
import org.librehu.dashcam.record.CamProblem
import org.librehu.dashcam.record.CamState
import org.librehu.dashcam.record.CamStatus
import org.librehu.dashcam.record.CameraRecorder
import org.librehu.dashcam.record.CopyRecorder
import org.librehu.dashcam.record.EncodeRecorder
import org.librehu.dashcam.record.RecorderHost
import org.librehu.dashcam.storage.SegmentStore
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** What the screens show. */
data class DashcamState(
    val recording: Boolean = false,
    val stamp: String? = null,
    val segmentSince: Long = 0L,
    val error: String? = null,
    val protectedAt: Long = 0L,
)

/**
 * Foreground service recording every enabled camera at once, in a loop of segments shared by all cameras (one file
 * per camera and segment, `<yyyyMMdd_HHmmss>_<camera>`): starts / stops with the head unit, the ignition (LibreHU-service)
 * or the screen as set, keeps free space by deleting the oldest loop segments, writes the subtitles / GPS track next
 * to each video, protects segments on request ([ACTION_PROTECT]: the previous segment and the current one of every
 * camera go to `Protected/`), and tells the user what goes wrong with short messages.
 */
class DashcamService :
    Service(),
    RecorderHost {
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var settings: Settings
    private var store: SegmentStore? = null
    private val recorders = ConcurrentHashMap<String, CameraRecorder>()
    private val tracks = ConcurrentHashMap<File, TrackLogger>()
    private val protectedStamps = mutableSetOf<String>()
    private val waiting = mutableSetOf<String>()
    private var previousStamp: String? = null
    private var screenReceiver: BroadcastReceiver? = null

    /** Foreground service types in use, 0 = not in the foreground. */
    private var fgType = 0
    private var wakeLock: PowerManager.WakeLock? = null
    private var overlay: OverlayConfig = OverlayConfig.DEFAULT
    private var gforceOn = false
    private var ticks = 0

    /** Last « storage almost full » alert (elapsed realtime), 0 = none yet. */
    private var storageAlertAt = 0L

    @Volatile
    private var currentStamp = SegmentStore.stamp()

    @Volatile
    private var overlayValues: OverlayValues? = null

    override val stamp: String
        get() = currentStamp

    private val rotateTask = Runnable { rotate() }

    /** Overlay changed in the settings while recording: used at once (no restart). */
    private val prefsListener =
        android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key != "overlay" || recorders.isEmpty()) return@OnSharedPreferenceChangeListener
            overlay = settings.overlay
            LocationHub.wantAddress(overlay.address && overlay.element(OverlayKind.POSITION).enabled)
            val g = overlay.element(OverlayKind.GFORCE).enabled
            if (g && !gforceOn) GForce.start(this, settings.gSource, settings.gravity, settings.gInvert, carSpeedSource())
            if (!g && gforceOn) GForce.stop()
            gforceOn = g
        }
    private val stopAfterAcc = Runnable { stopRecording(byUser = false) }

    private val ticker =
        object : Runnable {
            override fun run() {
                tick()
                main.postDelayed(this, 1000)
            }
        }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        alive = true
        settings = Settings(this)
        settings.migrate()
        settings.register(prefsListener)
        CarLink.start(this)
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
                        Intent.ACTION_SCREEN_OFF -> if (!settings.recordScreenOff) stopRecorders()
                        Intent.ACTION_SCREEN_ON -> if (recorders.isEmpty() && settings.wanted) startRecording()
                        Intent.ACTION_SHUTDOWN -> stopRecorders()
                    }
                }
            }
        screenReceiver = receiver
        ContextCompat.registerReceiver(this, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        // The ignition, also while running (the manifest receiver covers a stopped app).
        scope.launch {
            CarLink.acc.drop(1).collect { on ->
                if (on == true) accOn() else if (on == false) accOff()
            }
        }
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        if (!goForeground()) {
            // Android 14+ refused the foreground service (started while the app was in the background): ask the
            // user to start the recording from the notification instead of crashing.
            askToStart(this)
            stopSelf()
            return START_NOT_STICKY
        }
        when (intent?.action ?: ACTION_START) {
            ACTION_START -> startRecording()
            ACTION_STOP -> stopRecording(byUser = true)
            ACTION_PROTECT -> protect()
            ACTION_RELOAD -> if (recorders.isNotEmpty()) restartRecorders()
            ACTION_ACC_ON -> accOn()
            ACTION_ACC_OFF -> accOff()
        }
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Swiped away from the recent apps: keep recording. Android 14+ keeps the foreground service and refuses a
        // new camera start from the background.
        if (settings.wanted && Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) send(this, ACTION_START)
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        stopRecorders()
        settings.unregister(prefsListener)
        screenReceiver?.let { runCatching { unregisterReceiver(it) } }
        CarLink.stop(this)
        scope.cancel()
        alive = false
        instance = null
        super.onDestroy()
    }

    /**
     * Shows the recording notification as a foreground service. Returns false when Android refuses the foreground
     * service (Android 14+: camera, microphone and location need the app on screen or a tap on its notification).
     */
    private fun goForeground(): Boolean {
        val nm = getSystemService(NotificationManager::class.java)
        createChannel(this)
        val open =
            PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val action = { a: String, code: Int ->
            PendingIntent.getService(this, code, Intent(this, DashcamService::class.java).setAction(a), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
        val count = recorders.size
        val n =
            Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_rec)
                .setContentTitle(getString(if (count > 0) R.string.notif_recording else R.string.notif_ready))
                .setContentText(if (count > 0) resources.getQuantityString(R.plurals.cameras_recording, count, count) else null)
                .setContentIntent(open)
                .setOngoing(true)
                .apply {
                    // Protect and Stop only while recording (the « ready » notification protected old segments).
                    if (count > 0) {
                        addAction(Notification.Action.Builder(null, getString(R.string.protect), action(ACTION_PROTECT, 1)).build())
                        addAction(Notification.Action.Builder(null, getString(R.string.stop), action(ACTION_STOP, 2)).build())
                    }
                }.build()
        var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
        if (granted(Manifest.permission.ACCESS_FINE_LOCATION)) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        if (granted(Manifest.permission.RECORD_AUDIO)) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        if (type == fgType) {
            // Same types: only the text changes (a new startForeground would be checked again by Android 14+).
            nm.notify(NOTIF_ID, n)
            return true
        }
        for (t in listOf(type, ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA)) {
            try {
                ServiceCompat.startForeground(this, NOTIF_ID, n, t)
                fgType = t
                cancelAsk(this)
                return true
            } catch (e: SecurityException) {
                Log.w(TAG, "foreground service type $t refused", e)
            } catch (e: IllegalStateException) {
                // ForegroundServiceStartNotAllowedException (Android 12+)
                Log.w(TAG, "foreground service type $t refused", e)
            }
        }
        if (fgType != 0) nm.notify(NOTIF_ID, n)
        return fgType != 0
    }

    private fun granted(p: String) = ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    // --- Start / stop ---

    private fun startRecording() {
        main.removeCallbacks(stopAfterAcc)
        if (recorders.isNotEmpty()) {
            settings.wanted = true
            return
        }
        // Checks first: before 21/12/2026 « wanted » and the watchdog were set even without a camera or the camera
        // permission, and the watchdog woke the service every 3 minutes for the same alert.
        val cameras = settings.cameras.filter { it.enabled }
        if (cameras.isEmpty()) {
            state.value = DashcamState(error = getString(R.string.error_no_camera))
            Notify.toast(this, R.string.error_no_camera)
            cannotStart()
            return
        }
        if (!granted(Manifest.permission.CAMERA)) {
            state.value = DashcamState(error = getString(R.string.error_permission))
            Notify.alert(this, R.string.error_permission)
            cannotStart()
            return
        }
        settings.wanted = true
        KeepAlive.scheduleWatchdog(this)
        if (settings.keepAliveRoot) KeepAlive.applyRoot(this)
        store = SegmentStore(this, settings.volume)
        overlay = settings.overlay
        LocationHub.wantAddress(overlay.address && overlay.element(OverlayKind.POSITION).enabled)
        LocationHub.start(this)
        gforceOn = overlay.element(OverlayKind.GFORCE).enabled
        if (gforceOn) GForce.start(this, settings.gSource, settings.gravity, settings.gInvert, carSpeedSource())
        currentStamp = SegmentStore.stamp()
        previousStamp = null
        protectedStamps.clear()
        overlayValues = OverlayData.current(this, settings, overlay)
        if (cameras.any { it.audio }) AudioHub.start(this, settings.mic, settings.usbMic)
        for (c in cameras) {
            val r = if (c.effectiveMode == RecordMode.COPY) CopyRecorder(c, this) else EncodeRecorder(this, c, this)
            Previews.surfaces[c.id]?.let { r.attachPreview(it) }
            recorders[c.id] = r
            r.start()
        }
        acquireWakeLock()
        state.value = DashcamState(recording = true, stamp = currentStamp, segmentSince = System.currentTimeMillis())
        main.removeCallbacks(rotateTask)
        main.postDelayed(rotateTask, settings.segmentMinutes * 60_000L)
        main.removeCallbacks(ticker)
        main.postDelayed(ticker, 1000)
        goForeground()
        Notify.toast(this, resources.getQuantityString(R.plurals.toast_started, cameras.size, cameras.size))
    }

    /** Nothing to record: leave the foreground (no « ready » notification left behind) and stop. */
    private fun cannotStart() {
        if (recorders.isNotEmpty()) return
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        fgType = 0
        stopSelf()
    }

    private fun stopRecording(byUser: Boolean) {
        if (byUser) {
            settings.wanted = false
            KeepAlive.cancelWatchdog(this)
        }
        val was = recorders.isNotEmpty()
        stopRecorders()
        if (was) Notify.toast(this, R.string.toast_stopped)
        if (byUser || !settings.wanted) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            fgType = 0
            stopSelf()
        } else {
            goForeground()
        }
    }

    private fun stopRecorders() {
        main.removeCallbacks(rotateTask)
        main.removeCallbacks(ticker)
        val list = recorders.values.toList()
        recorders.clear()
        // All told first: the waits run together, not one after the other (this is the main thread).
        list.forEach { it.requestStop() }
        list.forEach { it.stop() }
        AudioHub.stop()
        tracks.values.forEach { it.close() }
        tracks.clear()
        if (gforceOn) GForce.stop()
        gforceOn = false
        LocationHub.stop(this)
        cameraStatus.value = emptyMap()
        releaseWakeLock()
        state.value = state.value.copy(recording = false)
    }

    private fun restartRecorders() {
        stopRecorders()
        startRecording()
    }

    private fun accOn() {
        main.removeCallbacks(stopAfterAcc)
        if (settings.startOnAcc && recorders.isEmpty()) {
            startRecording()
            if (recorders.isNotEmpty()) Notify.toast(this, R.string.toast_acc_on)
        }
    }

    private fun accOff() {
        if (recorders.isEmpty()) return
        when (val m = settings.afterAccMinutes) {
            0 -> stopRecording(byUser = false)
            -1 -> Unit
            else -> {
                main.removeCallbacks(stopAfterAcc)
                main.postDelayed(stopAfterAcc, m * 60_000L)
                Notify.toast(this, resources.getQuantityString(R.plurals.toast_acc_off_delay, m, m))
            }
        }
    }

    // --- Segments ---

    private fun rotate() {
        previousStamp = currentStamp
        currentStamp = SegmentStore.stamp()
        recorders.values.forEach { it.rotate(currentStamp) }
        state.value = state.value.copy(stamp = currentStamp, segmentSince = System.currentTimeMillis())
        main.postDelayed(rotateTask, settings.segmentMinutes * 60_000L)
    }

    private fun protect() {
        val s = store ?: return
        val stamps = listOfNotNull(previousStamp, currentStamp)
        synchronized(protectedStamps) { protectedStamps.addAll(stamps) }
        stamps.forEach { s.protect(it) }
        state.value = state.value.copy(protectedAt = System.currentTimeMillis())
        Notify.toast(this, R.string.protected_done)
    }

    /** Every second: overlay values, subtitles, storage (every 10 s), camera states for the screens. */
    private fun tick() {
        val v = OverlayData.current(this, settings, overlay)
        overlayValues = v
        val line = OverlayData.subtitle(v)
        val fix = LocationHub.fix.value
        tracks.values.forEach { it.tick(fix, line) }
        cameraStatus.value = recorders.mapValues { it.value.status.value }
        if (++ticks % 10 == 0) {
            // A location permission given since the start: the GPS starts now (position, speed, track).
            LocationHub.retry(this)
            val s = store ?: return
            val keep = settings.keepFreeMb * 1024L * 1024L
            s.enforce(keep, currentStamp)
            // Storage almost full: said again every 10 minutes at most (it was every 10 s, a toast while driving).
            val now = SystemClock.elapsedRealtime()
            if (s.freeBytes() < keep / 2 && (storageAlertAt == 0L || now - storageAlertAt >= STORAGE_ALERT_MS)) {
                storageAlertAt = now
                Notify.alert(this, R.string.toast_storage_full)
            }
        }
    }

    // --- RecorderHost ---

    override fun file(
        stamp: String,
        camera: CameraConfig,
        extension: String,
    ): File {
        val s = store ?: SegmentStore(this, settings.volume).also { store = it }
        s.enforce(settings.keepFreeMb * 1024L * 1024L, stamp)
        val prot = synchronized(protectedStamps) { stamp in protectedStamps }
        val f = s.file(stamp, camera.key, extension, prot)
        runCatching { tracks[f] = TrackLogger(f, settings.gps) }
        return f
    }

    override fun closed(
        file: File,
        camera: CameraConfig,
        bytes: Long,
        durationMs: Long,
    ) {
        tracks.remove(file)?.close()
        if (durationMs >= 20_000) settings.setMeasuredRate(camera.id, bytes * 1000 / durationMs)
    }

    override fun overlayConfig(): OverlayConfig = overlay

    override fun overlayValues(): OverlayValues = overlayValues ?: OverlayData.current(this, settings, overlay)

    override fun statusChanged(
        camera: CameraConfig,
        status: CamStatus,
    ) {
        main.post {
            cameraStatus.value = recorders.mapValues { it.value.status.value }
            if (recorders[camera.id] == null) return@post
            if (status.state == CamState.WAITING) {
                waiting.add(camera.id)
                Notify.toast(this, getString(problemText(status.problem), camera.name))
            } else if (status.state == CamState.RECORDING && waiting.remove(camera.id)) {
                Notify.toast(this, getString(R.string.toast_camera_back, camera.name))
            }
        }
    }

    private fun carSpeedSource() =
        when (overlay.speedSource) {
            SpeedSource.OBD -> org.librehu.dashcam.car.ValueSource.OBD
            SpeedSource.CAN -> org.librehu.dashcam.car.ValueSource.CAN
            SpeedSource.GPS -> null
            SpeedSource.AUTO -> org.librehu.dashcam.car.ValueSource.AUTO
        }

    private fun acquireWakeLock() {
        if (wakeLock != null) return
        wakeLock =
            getSystemService(PowerManager::class.java)
                ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "LibreHU:Dashcam")
                ?.apply {
                    setReferenceCounted(false)
                    acquire(12 * 60 * 60_000L)
                }
    }

    private fun releaseWakeLock() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }

    /** Live pictures asked for by the screens: camera id → surface. */
    object Previews {
        val surfaces = ConcurrentHashMap<String, Surface>()
    }

    companion object {
        private const val TAG = "DashcamService"
        private const val CHANNEL = "dashcam"
        private const val NOTIF_ID = 1
        private const val NOTIF_ASK_ID = 2
        private const val STORAGE_ALERT_MS = 10 * 60_000L
        const val ACTION_START = "org.librehu.dashcam.action.START"
        const val ACTION_STOP = "org.librehu.dashcam.action.STOP"
        const val ACTION_PROTECT = "org.librehu.dashcam.action.PROTECT"
        const val ACTION_RELOAD = "org.librehu.dashcam.action.RELOAD"
        const val ACTION_ACC_ON = "org.librehu.dashcam.action.ACC_ON"
        const val ACTION_ACC_OFF = "org.librehu.dashcam.action.ACC_OFF"

        val state = MutableStateFlow(DashcamState())

        /** Camera id → its state, while recording. */
        val cameraStatus = MutableStateFlow<Map<String, CamStatus>>(emptyMap())

        @Volatile
        var alive = false
            private set

        @Volatile
        private var instance: DashcamService? = null

        fun send(
            context: Context,
            action: String,
        ) {
            ContextCompat.startForegroundService(context, Intent(context, DashcamService::class.java).setAction(action))
        }

        /**
         * Starts the service from the background (start-up, watchdog alarm, ignition). Android 14+ (target 34+) refuses
         * a camera / microphone foreground service started while the app is not on screen, and Android 15 refuses it
         * from BOOT_COMPLETED: then the « Dashcam ready » notification asks the user to start it (a tap on a
         * notification is allowed to start it). A service already running is in the foreground and takes the action
         * directly. The head units (Android 9 and 10) start it directly.
         */
        fun startFromBackground(
            context: Context,
            action: String,
        ) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE || alive || onScreen()) {
                try {
                    send(context, action)
                } catch (e: IllegalStateException) {
                    // ForegroundServiceStartNotAllowedException (Android 12+): background start refused.
                    Log.w(TAG, "background start refused", e)
                    askToStart(context)
                }
            } else {
                askToStart(context)
            }
        }

        /** True when an activity of this app is on screen. */
        private fun onScreen(): Boolean {
            val info = ActivityManager.RunningAppProcessInfo()
            ActivityManager.getMyMemoryState(info)
            return info.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
        }

        private fun createChannel(context: Context) {
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, context.getString(R.string.app_name), NotificationManager.IMPORTANCE_LOW),
            )
        }

        /** « Dashcam ready » notification: a tap (or « Record ») starts the recording. */
        fun askToStart(context: Context) {
            createChannel(context)
            val start =
                PendingIntent.getForegroundService(
                    context,
                    3,
                    Intent(context, DashcamService::class.java).setAction(ACTION_START),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
            val n =
                Notification.Builder(context, CHANNEL)
                    .setSmallIcon(R.drawable.ic_stat_rec)
                    .setContentTitle(context.getString(R.string.notif_ready))
                    .setContentIntent(start)
                    .setAutoCancel(true)
                    .addAction(Notification.Action.Builder(null, context.getString(R.string.record), start).build())
                    .build()
            runCatching { context.getSystemService(NotificationManager::class.java).notify(NOTIF_ASK_ID, n) }
        }

        /** Removes the « Dashcam ready » notification once recording runs. */
        private fun cancelAsk(context: Context) {
            context.getSystemService(NotificationManager::class.java).cancel(NOTIF_ASK_ID)
        }

        /** Shows camera [id] live in [surface] (null = stop showing it). */
        fun attachPreview(
            id: String,
            surface: Surface?,
        ) {
            if (surface == null) Previews.surfaces.remove(id) else Previews.surfaces[id] = surface
            instance?.recorders?.get(id)?.attachPreview(surface)
        }

        fun problemText(p: CamProblem): Int =
            when (p) {
                CamProblem.MISSING -> R.string.problem_missing
                CamProblem.NO_ACCESS -> R.string.problem_access
                CamProblem.BANDWIDTH -> R.string.problem_bandwidth
                CamProblem.ENCODER -> R.string.problem_encoder
                CamProblem.BUSY -> R.string.problem_busy
                CamProblem.FAILED, CamProblem.NONE -> R.string.problem_failed
            }
    }

    init {
        instance = this
    }
}
