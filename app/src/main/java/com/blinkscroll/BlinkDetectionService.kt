package com.blinkscroll

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.util.Size
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarkerResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class BlinkDetectionService : LifecycleService() {

    private lateinit var prefsManager: PrefsManager
    private lateinit var analysisExecutor: ExecutorService
    private val mainHandler = Handler(Looper.getMainLooper())

    private var cameraProvider: ProcessCameraProvider? = null
    private var faceLandmarker: FaceLandmarker? = null

    @Volatile
    private var sensitivity: Float = PrefsManager.DEFAULT_SENSITIVITY

    @Volatile
    private var holdDurationMs: Long = PrefsManager.DEFAULT_HOLD_DURATION_MS

    @Volatile
    private var cooldownMs: Long = PrefsManager.DEFAULT_COOLDOWN_MS

    private val blinkLock = Any()
    private var blinkStartTimeMs: Long = 0L
    private var lastScrollTimeMs: Long = 0L
    private var hasTriggeredForCurrentBlink: Boolean = false
    private var lastFrameTimeMs: Long = 0L
    private var isStarted: Boolean = false

    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        when (key) {
            PrefsManager.KEY_SENSITIVITY -> sensitivity = prefsManager.sensitivity
            PrefsManager.KEY_HOLD_DURATION_MS -> holdDurationMs = prefsManager.holdDurationMs
            PrefsManager.KEY_COOLDOWN_MS -> cooldownMs = prefsManager.cooldownMs
        }
    }

    override fun onCreate() {
        super.onCreate()
        prefsManager = PrefsManager(this)
        loadSettings()
        prefsManager.registerListener(prefsListener)
        analysisExecutor = Executors.newSingleThreadExecutor()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)

        if (intent?.action == ACTION_STOP) {
            stopDetectionAndSelf()
            return START_NOT_STICKY
        }

        val notification = buildNotification()
        val foregroundType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, foregroundType)

        if (!isStarted) {
            isStarted = true
            _isRunning.value = true
            initFaceLandmarker()
            startCameraAnalysis()
        }

        return START_STICKY
    }

    override fun onDestroy() {
        prefsManager.unregisterListener(prefsListener)
        cameraProvider?.unbindAll()
        cameraProvider = null

        val landmarkerToClose = faceLandmarker
        faceLandmarker = null
        analysisExecutor.execute {
            try {
                landmarkerToClose?.close()
            } catch (e: Exception) {
                Log.w(TAG, "Error closing FaceLandmarker", e)
            }
        }
        analysisExecutor.shutdown()

        isStarted = false
        _isRunning.value = false
        super.onDestroy()
    }

    private fun loadSettings() {
        sensitivity = prefsManager.sensitivity
        holdDurationMs = prefsManager.holdDurationMs
        cooldownMs = prefsManager.cooldownMs
    }

    private fun initFaceLandmarker() {
        try {
            val baseOptions = BaseOptions.builder()
                .setModelAssetPath(MODEL_ASSET_PATH)
                .build()

            val options = FaceLandmarker.FaceLandmarkerOptions.builder()
                .setBaseOptions(baseOptions)
                .setRunningMode(RunningMode.LIVE_STREAM)
                .setNumFaces(1)
                .setMinFaceDetectionConfidence(0.5f)
                .setMinFacePresenceConfidence(0.5f)
                .setMinTrackingConfidence(0.5f)
                .setOutputFaceBlendshapes(true)
                .setResultListener { result, _ ->
                    handleLandmarkerResult(result)
                }
                .setErrorListener { error ->
                    Log.e(TAG, "MediaPipe FaceLandmarker error: ${error.message}", error)
                }
                .build()

            faceLandmarker = FaceLandmarker.createFromOptions(this, options)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize FaceLandmarker", e)
            stopDetectionAndSelf()
        }
    }

    private fun startCameraAnalysis() {
        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener({
            try {
                val provider = providerFuture.get()
                cameraProvider = provider

                val resolutionSelector = ResolutionSelector.Builder()
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            TARGET_RESOLUTION,
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER
                        )
                    )
                    .build()

                val imageAnalysis = ImageAnalysis.Builder()
                    .setResolutionSelector(resolutionSelector)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .build()

                imageAnalysis.setAnalyzer(analysisExecutor) { imageProxy ->
                    analyzeFrame(imageProxy)
                }

                provider.unbindAll()
                provider.bindToLifecycle(
                    this,
                    CameraSelector.DEFAULT_FRONT_CAMERA,
                    imageAnalysis
                )
            } catch (e: Exception) {
                Log.e(TAG, "Failed to bind CameraX use cases", e)
                stopDetectionAndSelf()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun analyzeFrame(imageProxy: ImageProxy) {
        try {
            val landmarker = faceLandmarker ?: return
            val rawBitmap = imageProxy.toBitmap()
            val rotatedBitmap = rotateAndMirrorBitmap(rawBitmap, imageProxy.imageInfo.rotationDegrees)
            if (rotatedBitmap !== rawBitmap) {
                rawBitmap.recycle()
            }

            val mpImage = BitmapImageBuilder(rotatedBitmap).build()

            var frameTimeMs = SystemClock.uptimeMillis()
            if (frameTimeMs <= lastFrameTimeMs) {
                frameTimeMs = lastFrameTimeMs + 1L
            }
            lastFrameTimeMs = frameTimeMs

            landmarker.detectAsync(mpImage, frameTimeMs)
        } catch (e: Exception) {
            Log.w(TAG, "Frame analysis error", e)
        } finally {
            imageProxy.close()
        }
    }

    private fun rotateAndMirrorBitmap(source: Bitmap, rotationDegrees: Int): Bitmap {
        val matrix = Matrix().apply {
            if (rotationDegrees != 0) {
                postRotate(rotationDegrees.toFloat())
            }
            postScale(-1f, 1f)
        }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, false)
    }

    private fun handleLandmarkerResult(result: FaceLandmarkerResult) {
        val blendshapesOpt = result.faceBlendshapes()
        if (!blendshapesOpt.isPresent || blendshapesOpt.get().isEmpty()) {
            synchronized(blinkLock) {
                blinkStartTimeMs = 0L
                hasTriggeredForCurrentBlink = false
            }
            return
        }

        val categories = blendshapesOpt.get()[0]
        var eyeBlinkLeft = 0f
        var eyeBlinkRight = 0f

        for (category in categories) {
            when (category.categoryName()) {
                BLENDSHAPE_EYE_BLINK_LEFT -> eyeBlinkLeft = category.score()
                BLENDSHAPE_EYE_BLINK_RIGHT -> eyeBlinkRight = category.score()
            }
        }

        val threshold = sensitivity
        val requiredHoldMs = holdDurationMs
        val requiredCooldownMs = cooldownMs
        val now = SystemClock.uptimeMillis()
        var shouldTriggerScroll = false

        synchronized(blinkLock) {
            val bothEyesClosed = eyeBlinkLeft >= threshold && eyeBlinkRight >= threshold
            if (bothEyesClosed) {
                if (blinkStartTimeMs == 0L) {
                    blinkStartTimeMs = now
                } else {
                    val closedDuration = now - blinkStartTimeMs
                    val sinceLastScroll = now - lastScrollTimeMs
                    if (!hasTriggeredForCurrentBlink &&
                        closedDuration >= requiredHoldMs &&
                        sinceLastScroll >= requiredCooldownMs
                    ) {
                        shouldTriggerScroll = true
                        hasTriggeredForCurrentBlink = true
                        lastScrollTimeMs = now
                    }
                }
            } else {
                blinkStartTimeMs = 0L
                hasTriggeredForCurrentBlink = false
            }
        }

        if (shouldTriggerScroll) {
            mainHandler.post {
                AutoScrollAccessibilityService.performScrollDown()
            }
        }
    }

    private fun stopDetectionAndSelf() {
        isStarted = false
        _isRunning.value = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                setShowBadge(false)
                enableVibration(false)
                setSound(null, null)
            }
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openAppPendingIntent = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, BlinkDetectionService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(getString(R.string.notification_text))
            .setContentIntent(openAppPendingIntent)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(
                0,
                getString(R.string.notification_action_stop),
                stopPendingIntent
            )
            .build()
    }

    companion object {
        private const val TAG = "BlinkDetectionService"
        private const val MODEL_ASSET_PATH = "face_landmarker.task"
        private const val BLENDSHAPE_EYE_BLINK_LEFT = "eyeBlinkLeft"
        private const val BLENDSHAPE_EYE_BLINK_RIGHT = "eyeBlinkRight"

        private const val CHANNEL_ID = "blink_detection_channel"
        private const val NOTIFICATION_ID = 1001
        private val TARGET_RESOLUTION = Size(640, 480)

        const val ACTION_START = "com.blinkscroll.action.START"
        const val ACTION_STOP = "com.blinkscroll.action.STOP"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        fun start(context: Context) {
            val intent = Intent(context, BlinkDetectionService::class.java).apply {
                action = ACTION_START
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, BlinkDetectionService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
