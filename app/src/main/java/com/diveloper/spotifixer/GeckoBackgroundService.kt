package com.diveloper.spotifixer

import AudioFocusHelper
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.content.getSystemService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController
import kotlin.coroutines.resume
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import kotlin.math.roundToInt

class GeckoBackgroundService : Service() {

    private var geckoView: GeckoView? = null
    private var session: GeckoSession? = null
    private lateinit var wakeLock: PowerManager.WakeLock
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var audioFocusHelper: AudioFocusHelper

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var uBlockExtension: WebExtension? = null
    private var autoDeviceExtension: WebExtension? = null
    private var lastSettings: FixerSettings? = null

    private val NOTIFICATION_ID = 1001
    private val CHANNEL_ID = "gecko_background_channel"

    private val WAKELOCK_TIMEOUT_MS = 10 * 60 * 1000L
    private val RENEWAL_INTERVAL_MS = 8 * 60 * 1000L

//    private var mediaSession: MediaSession? = null
//    private var systemAudioManager: AudioManager? = null
//    private var mediaFocusRequest: AudioFocusRequest? = null

    enum class VolumeSyncMode {
        DELTA,
        SYNC
    }

    private var volumeSyncExtension: WebExtension? = null
    private var volumeSyncMode: VolumeSyncMode = VolumeSyncMode.DELTA
    private var volumeSyncPort: WebExtension.Port? = null

    private var headsetPauseExtension: WebExtension? = null
    private var headsetPort: WebExtension.Port? = null

    companion object {
        private var _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()
        private var _isLoading = MutableStateFlow(false)
        val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

        var onPageStart: (() -> Unit)? = null
        var onPageStop: (() -> Unit)? = null

        fun start(context: Context) {
            _isLoading.value = true
            val intent = Intent(context, GeckoBackgroundService::class.java)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            _isLoading.value = false
            val intent = Intent(context, GeckoBackgroundService::class.java)
            context.stopService(intent)
        }
    }

    override fun onCreate() {
        super.onCreate()

        _isRunning.value = true

        val powerManager = getSystemService(POWER_SERVICE) as PowerManager
        wakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "SpotiFixer::GeckoBackgroundWaveLock"
        )
        wakeLock.acquire(WAKELOCK_TIMEOUT_MS)
        handler.postDelayed(renewalRunnable, RENEWAL_INTERVAL_MS)

        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification())

        val app = application as MyApplication
        val runtime = app.geckoRuntime

        audioFocusHelper = AudioFocusHelper(this)
        audioFocusHelper.requestAudioFocus()

        session = GeckoSession().apply {
            settings.allowJavascript = true
            settings.useTrackingProtection = true
            settings.userAgentMode = GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
            settings.viewportMode = GeckoSessionSettings.VIEWPORT_MODE_DESKTOP

            permissionDelegate = object : GeckoSession.PermissionDelegate {
                override fun onContentPermissionRequest(
                    session: GeckoSession,
                    perm: GeckoSession.PermissionDelegate.ContentPermission
                ): GeckoResult<Int> {
                    return if (
                        perm.permission ==
                        GeckoSession.PermissionDelegate.PERMISSION_MEDIA_KEY_SYSTEM_ACCESS ||
                        perm.permission ==
                        GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE
                    ) {
                        GeckoResult.fromValue(
                            GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW
                        )
                    } else {
                        GeckoResult.fromValue(
                            GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY
                        )
                    }
                }
            }

            progressDelegate = object : GeckoSession.ProgressDelegate {
                override fun onPageStart(p0: GeckoSession, p1: String) {
                    handler.post {
                        onPageStart?.invoke()
                    }
                    _isLoading.value = true
                }

                override fun onPageStop(p0: GeckoSession, p1: Boolean) {
                    handler.post {
                        onPageStop?.invoke()
                    }
                    _isLoading.value = false
                }
            }
        }

        session?.open(runtime)
        session?.setPriorityHint(GeckoSession.PRIORITY_HIGH)
        session?.setActive(true)

        serviceScope.launch {
            val flow = getSettings().distinctUntilChanged()

            // 1. Стартовое состояние — до загрузки страницы, чтобы не было гонки с uBlock
            val initial = flow.first()
            lastSettings = initial
            applyEngineSettings(runtime, prev = null, current = initial)

            // Headphones pause fix
            // Headphones pause fix
            setExtensionEnabled(
                runtime = runtime,
                uri = "resource://android/assets/headsetPause/",
                enabled = true,
                currentExt = headsetPauseExtension,
                onInstalled = { ext ->
                    headsetPauseExtension = ext
                    ext?.let { attachHeadsetPortDelegate(it) }
                },
                onEnabled = { ext ->
                    attachHeadsetPortDelegate(ext)
                }
            )
            registerHeadsetReceiver()

            handler.post {
                val s = session ?: return@post
                geckoView = GeckoView(this@GeckoBackgroundService).apply {
                    setSession(s)
                }
                attachGeckoViewToWindow()
                s.loadUri("https://open.spotify.com/")
            }

            // 2. Изменения в рантайме
            flow.collect { current ->
                val prev = lastSettings
                if (prev != current) {
                    lastSettings = current
                    applyEngineSettings(runtime, prev = prev, current = current)
                }
            }
        }
    }

    private suspend fun applyEngineSettings(
        runtime: GeckoRuntime,
        prev: FixerSettings?,
        current: FixerSettings
    ) {
        var needsReload = false

        if (prev?.useJSAdblock != current.useJSAdblock) {
            //setJsAdblockEnabled(current.useJSAdblock)
        }

        if (prev?.useUBlockOrigin != current.useUBlockOrigin) {
            setExtensionEnabled(
                runtime = runtime,
                uri = "resource://android/assets/uBlock0/",
                enabled = current.useUBlockOrigin,
                currentExt = uBlockExtension,
                onInstalled = { uBlockExtension = it }
            )
            needsReload = true
        }

        if (prev?.useAutoDeviceSelect != current.useAutoDeviceSelect) {
            setExtensionEnabled(
                runtime = runtime,
                uri = "resource://android/assets/autoDeviceSelect/",
                enabled = current.useAutoDeviceSelect,
                currentExt = autoDeviceExtension,
                onInstalled = { autoDeviceExtension = it }
            )
            needsReload = true
        }

        val volumeFixToggled = prev?.useVolumeFix != current.useVolumeFix
        if (volumeFixToggled) {
            setExtensionEnabled(
                runtime = runtime,
                uri = "resource://android/assets/volumeSync/",
                enabled = current.useVolumeFix,
                currentExt = volumeSyncExtension,
                onInstalled = { ext ->
                    volumeSyncExtension = ext
                    ext?.let {
                        attachVolumeMessageDelegate(it)
                        attachVolumePortDelegate(it)
                    }
                },
                onEnabled = { ext ->
                    attachVolumeMessageDelegate(ext)
                    attachVolumePortDelegate(ext)
                    sendVolumeModeToContent(current)
                }
            )
            needsReload = true
        }

        val modeChanged = prev?.volumeSyncMode != current.volumeSyncMode
        val anchorChanged = prev?.volumeAnchor != current.volumeAnchor
        if (current.useVolumeFix && (modeChanged || anchorChanged || volumeFixToggled)) {
            volumeSyncMode = if (current.volumeSyncMode.equals("delta", ignoreCase = true)) {
                VolumeSyncMode.DELTA
            } else {
                VolumeSyncMode.SYNC
            }
            sendVolumeModeToContent(current)
        }

        if (prev != null && needsReload) {
            handler.post {
                session?.reload()
            }
        }
    }

    private suspend fun setExtensionEnabled(
        runtime: GeckoRuntime,
        uri: String,
        enabled: Boolean,
        currentExt: WebExtension?,
        onInstalled: (WebExtension?) -> Unit,
        onEnabled: ((WebExtension) -> Unit)? = null
    ) {
        val controller = runtime.webExtensionController

        if (enabled) {
            if (currentExt != null) {
                awaitGeckoResult(controller.enable(currentExt, WebExtensionController.EnableSource.USER))
                onEnabled?.invoke(currentExt)
            } else {
                val installed = awaitGeckoResult(controller.installBuiltIn(uri))
                onInstalled(installed)
                if (installed != null) {
                    awaitGeckoResult(
                        controller.enable(installed, WebExtensionController.EnableSource.USER)
                    )
                    onEnabled?.invoke(installed)
                }
            }
        } else {
            currentExt?.let { ext ->
                awaitGeckoResult(controller.disable(ext, WebExtensionController.EnableSource.USER))
            }
        }
    }

    // Не используется. Заменен setExtensionEnabled
    private fun setUBlockEnabled(runtime: GeckoRuntime, enabled: Boolean) {
        val controller = runtime.webExtensionController
        val builtInUri = "resource://android/assets/uBlock0"

        if (enabled) {
            val current = uBlockExtension
            if (current != null) {
                controller.enable(current, WebExtensionController.EnableSource.USER)
            } else {
                controller.installBuiltIn(builtInUri).accept { extension ->
                    uBlockExtension = extension
                    if (extension != null) {
                        controller.enable(extension, WebExtensionController.EnableSource.USER)
                    }
                }
            }
        } else {
            uBlockExtension?.let { ext ->
                controller.disable(ext, WebExtensionController.EnableSource.USER)
            }
        }
    }

    private fun attachHeadsetPortDelegate(ext: WebExtension) {
        ext.setMessageDelegate(object : WebExtension.MessageDelegate {
            override fun onConnect(port: WebExtension.Port) {
                if (port.name == "spotifixer_headset") {
                    headsetPort = port
                    Log.d("HeadsetPause", "Port connected: ${port.name}")
                    port.setDelegate(object : WebExtension.PortDelegate {
                        override fun onPortMessage(message: Any, port: WebExtension.Port) {
                            Log.d("HeadsetPause", "Port message: $message")
                        }

                        override fun onDisconnect(port: WebExtension.Port) {
                            if (port == headsetPort) {
                                headsetPort = null
                                Log.d("HeadsetPause", "Port disconnected")
                            }
                        }
                    })
                }
            }
        }, "spotifixer_headset")
    }

    private fun attachVolumePortDelegate(ext: WebExtension) {
        ext.setMessageDelegate(object : WebExtension.MessageDelegate {
            override fun onConnect(port: WebExtension.Port) {
                if (port.name == "spotifixer_volume") {
                    volumeSyncPort = port
                    lastSettings?.let { sendVolumeModeToContent(it) }
                    Log.d("VolumeSync", "Port connected: ${port.name}")
                    port.setDelegate(object : WebExtension.PortDelegate {
                        override fun onPortMessage(message: Any, port: WebExtension.Port) {
                            val json = when (message) {
                                is JSONObject -> message
                                else -> JSONObject(message.toString())
                            }
                            handler.post {
                                applyVolumeMessage(json)
                            }
                        }

                        override fun onDisconnect(port: WebExtension.Port) {
                            if (port == volumeSyncPort) {
                                volumeSyncPort = null
                                Log.d("VolumeSync", "Port disconnected")
                            }
                        }
                    })
                }
            }

            override fun onMessage(
                nativeApp: String,
                message: Any,
                sender: WebExtension.MessageSender
            ): GeckoResult<Any>? {
                if (nativeApp != "spotifixer_volume") return null
                val json = when (message) {
                    is JSONObject -> message
                    else -> JSONObject(message.toString())
                }
                handler.post {
                    applyVolumeMessage(json)
                }
                return null
            }
        }, "spotifixer_volume")
    }

    private fun sendVolumeModeToContent(settings: FixerSettings) {
        val port = volumeSyncPort ?: return
        val normalizedMode = if (settings.volumeSyncMode.equals("delta", ignoreCase = true)) "delta" else "sync"
        val payload = JSONObject()
            .put("type", "set_mode")
            .put("mode", normalizedMode)
            .put("anchor", settings.volumeAnchor.toDouble().coerceIn(0.0, 1.0))
        Log.d("VolumeSync", "Posting set_mode to volumeSyncPort: $payload")
        port.postMessage(payload)
    }

    private fun sendPauseCommandToContent() {
        val port = headsetPort
        if (port == null) {
            Log.w("HeadsetPause", "headsetPort is null, cannot send pause")
            return
        }
        val payload = JSONObject().put("type", "pause_playback")
        Log.d("HeadsetPause", "Posting to headsetPort: $payload")
        port.postMessage(payload)
    }

    private val noisyAudioReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action
            val state = intent?.getIntExtra("state", -1) ?: -1
            Log.d("HeadsetPause", "onReceive: action=$action, state=$state")

            when (action) {
                AudioManager.ACTION_AUDIO_BECOMING_NOISY -> {
                    Log.d("HeadsetPause", "Audio becoming noisy -> sending pause")
                    sendPauseCommandToContent()
                }
                Intent.ACTION_HEADSET_PLUG -> {
                    if (state == 0) {
                        Log.d("HeadsetPause", "Headset unplugged (state=0) -> sending pause")
                        sendPauseCommandToContent()
                    }
                }
            }
        }
    }

    private fun registerHeadsetReceiver() {
        val filter = IntentFilter().apply {
            addAction(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
            addAction(Intent.ACTION_HEADSET_PLUG)
        }
        registerReceiver(noisyAudioReceiver, filter)
    }

    private fun unregisterHeadsetReceiver() {
        try {
            unregisterReceiver(noisyAudioReceiver)
        } catch (_: IllegalArgumentException) {
        }
    }

    private suspend fun <T> awaitGeckoResult(result: GeckoResult<T>): T? =
        suspendCancellableCoroutine { cont ->
            result.accept(
                { value ->
                    if (cont.isActive) cont.resume(value)
                },
                { error ->
                    android.util.Log.e("SpotiFixer", "GeckoResult failed", error)
                    if (cont.isActive) cont.resume(null)
                }
            )
        }

//    private val volumeFixFocusListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
//        if (lastSettings?.useVolumeFix != true) return@OnAudioFocusChangeListener
//        when (focusChange) {
//            AudioManager.AUDIOFOCUS_LOSS,
//            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
//                handler.postDelayed({
//                    if (lastSettings?.useVolumeFix == true) {
//                        requestVolumeFixAudioFocus()
//                    }
//                }, 300L)
//            }
//        }
//    }
//
//    private fun setVolumeFixEnabled(enabled: Boolean) {
//        if (enabled) {
//            initLocalMediaSession()
//        } else {
//            releaseLocalMediaSession()
//        }
//    }
//
//    private fun initLocalMediaSession() {
//        if (mediaSession != null) return
//
//        systemAudioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
//        mediaSession = MediaSession(this, "SpotiFixerLocalSession").apply {
//            setPlaybackToLocal(
//                AudioAttributes.Builder()
//                    .setUsage(AudioAttributes.USAGE_MEDIA)
//                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
//                    .build()
//            )
//            val state = PlaybackState.Builder()
//                .setActions(
//                    PlaybackState.ACTION_PLAY or
//                            PlaybackState.ACTION_PAUSE or
//                            PlaybackState.ACTION_PLAY_PAUSE or
//                            PlaybackState.ACTION_SKIP_TO_NEXT or
//                            PlaybackState.ACTION_SKIP_TO_PREVIOUS or
//                            PlaybackState.ACTION_SEEK_TO
//                )
//                .addCustomAction(
//                    "ACTION_LIKE",
//                    "Нравится",
//                    android.R.drawable.btn_plus
//                )
//                .setState(
//                    PlaybackState.STATE_PLAYING,
//                    PlaybackState.PLAYBACK_POSITION_UNKNOWN,
//                    1.0f
//                )
//                .build()
//            setPlaybackState(state)
//            isActive = true
//        }
//
//        requestVolumeFixAudioFocus()
//    }
//
//    private fun requestVolumeFixAudioFocus() {
//        val am = systemAudioManager ?: return
//        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
//            val req = mediaFocusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
//                .setAudioAttributes(
//                    AudioAttributes.Builder()
//                        .setUsage(AudioAttributes.USAGE_MEDIA)
//                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
//                        .build()
//                )
//                .setOnAudioFocusChangeListener(volumeFixFocusListener, handler)
//                .build()
//                .also { mediaFocusRequest = it }
//
//            am.requestAudioFocus(req)
//        } else {
//            @Suppress("DEPRECATION")
//            am.requestAudioFocus(
//                volumeFixFocusListener,
//                AudioManager.STREAM_MUSIC,
//                AudioManager.AUDIOFOCUS_GAIN
//            )
//        }
//    }
//
//    private fun releaseLocalMediaSession() {
//        val am = systemAudioManager
//        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
//            mediaFocusRequest?.let { am?.abandonAudioFocusRequest(it) }
//        } else {
//            @Suppress("DEPRECATION")
//            am?.abandonAudioFocus(volumeFixFocusListener)
//        }
//        mediaSession?.isActive = false
//        mediaSession?.release()
//        mediaSession = null
//        mediaFocusRequest = null
//        systemAudioManager = null
//    }

    private fun attachVolumeMessageDelegate(ext: WebExtension) {
        ext.setMessageDelegate(object : WebExtension.MessageDelegate {
            override fun onMessage(
                nativeApp: String,
                message: Any,
                sender: WebExtension.MessageSender
            ): GeckoResult<Any>? {
                if (nativeApp != "spotifixer_volume") return null

                val json = when (message) {
                    is JSONObject -> message
                    else -> JSONObject(message.toString())
                }

                handler.post {
                    applyVolumeMessage(json)
                }
                return null
            }
        }, "spotifixer_volume")
    }

    private fun applyVolumeMessage(json: JSONObject) {
        if (lastSettings?.useVolumeFix != true) return

        val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val maxStep = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val currentStep = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)

        when (json.optString("type")) {
            "volume_sync" -> {
                if (volumeSyncMode != VolumeSyncMode.SYNC) return
                val fraction = json.optDouble("volume", -1.0)
                if (fraction in 0.0..1.0) {
                    val targetStep = (fraction * maxStep).roundToInt().coerceIn(0, maxStep)
                    if (targetStep != currentStep) {
                        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetStep, 0)
                    }
                }
            }

            "volume_delta" -> {
                if (volumeSyncMode != VolumeSyncMode.DELTA) return
                val stepDelta = json.optInt("stepDelta", 0)
                if (stepDelta != 0) {
                    val targetStep = (currentStep + stepDelta).coerceIn(0, maxStep)
                    if (targetStep != currentStep) {
                        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetStep, 0)
                    }
                }
            }
        }
    }

    private val renewalRunnable = object : Runnable {
        override fun run() {
            if (::wakeLock.isInitialized && wakeLock.isHeld) {
                wakeLock.acquire(WAKELOCK_TIMEOUT_MS)
                handler.postDelayed(this, RENEWAL_INTERVAL_MS)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()

        onPageStop = null

        handler.removeCallbacks(renewalRunnable)

        if (::wakeLock.isInitialized && wakeLock.isHeld) {
            wakeLock.release()
        }

        // detach/close тоже на main
        handler.post {
            detachGeckoViewFromWindow()
            session?.close()
            geckoView?.releaseSession()
            session = null
            geckoView = null
        }

        audioFocusHelper.abandonAudioFocus()
        unregisterHeadsetReceiver()

        _isRunning.value = false

        serviceScope.cancel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun attachGeckoViewToWindow() {
        val view = geckoView ?: return
        val windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val params = WindowManager.LayoutParams(
            0, 0,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else
                WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.RGBA_8888
        )
        windowManager.addView(view, params)
    }

    private fun detachGeckoViewFromWindow() {
        try {
            val view = geckoView ?: return
            val windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
            windowManager.removeViewImmediate(view)
        } catch (_: Exception) {
            // Игнорируем
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Фоновый сервис для SpotiFixer (GeckoView)",
                NotificationManager.IMPORTANCE_LOW
            ).apply { setShowBadge(false) }
            getSystemService<NotificationManager>()?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this, 0, intent,
            PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("🎵 SpotiFixer включен! Откройте Spotify")
            .setContentText("Выключите SpotiFixer, когда закончите. Он расходует батарею в фоновом режиме.")
            .setSmallIcon(R.drawable.ic_notification)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()
    }
}