package com.blinkscroll

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.TextUtils
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.roundToLong

private val BgBlack = Color(0xFF0A0A0A)
private val SurfaceDark = Color(0xFF141414)
private val BorderDark = Color(0xFF262626)
private val TextPrimary = Color(0xFFFFFFFF)
private val TextSecondary = Color(0xFF8A8A8A)
private val StatusGreen = Color(0xFF22C55E)

private val MonochromeDarkColorScheme = darkColorScheme(
    primary = TextPrimary,
    onPrimary = BgBlack,
    background = BgBlack,
    onBackground = TextPrimary,
    surface = SurfaceDark,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceDark,
    onSurfaceVariant = TextSecondary,
    outline = BorderDark
)

class MainActivity : ComponentActivity() {

    private lateinit var prefsManager: PrefsManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefsManager = PrefsManager(this)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.parseColor("#0A0A0A")),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.parseColor("#0A0A0A"))
        )

        setContent {
            MaterialTheme(colorScheme = MonochromeDarkColorScheme) {
                BlinkScrollScreen(prefsManager = prefsManager)
            }
        }
    }
}

@Composable
private fun BlinkScrollScreen(prefsManager: PrefsManager) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val isServiceRunning by BlinkDetectionService.isRunning.collectAsState()

    var hasCameraPermission by remember { mutableStateOf(hasCameraPermission(context)) }
    var isAccessibilityEnabled by remember { mutableStateOf(isAccessibilityServiceEnabled(context)) }

    var sensitivity by remember { mutableFloatStateOf(prefsManager.sensitivity) }
    var holdDurationMs by remember { mutableLongStateOf(prefsManager.holdDurationMs) }
    var cooldownMs by remember { mutableLongStateOf(prefsManager.cooldownMs) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val cameraGranted = results[Manifest.permission.CAMERA] ?: hasCameraPermission(context)
        hasCameraPermission = cameraGranted
        isAccessibilityEnabled = isAccessibilityServiceEnabled(context)

        if (cameraGranted && isAccessibilityEnabled && !isServiceRunning) {
            BlinkDetectionService.start(context)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasCameraPermission = hasCameraPermission(context)
                isAccessibilityEnabled = isAccessibilityServiceEnabled(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val onToggleClick = {
        if (isServiceRunning) {
            BlinkDetectionService.stop(context)
        } else {
            when {
                !hasCameraPermission -> {
                    val permissions = buildList {
                        add(Manifest.permission.CAMERA)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            add(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }.toTypedArray()
                    permissionLauncher.launch(permissions)
                }

                !isAccessibilityEnabled -> {
                    openAccessibilitySettings(context)
                }

                else -> {
                    BlinkDetectionService.start(context)
                }
            }
        }
    }

    val missingPermissionText = when {
        !hasCameraPermission && !isAccessibilityEnabled -> "Izin kamera & aksesibilitas belum aktif"
        !hasCameraPermission -> "Izin kamera belum aktif"
        !isAccessibilityEnabled -> "Izin aksesibilitas belum aktif"
        else -> null
    }

    val onPermissionHintClick = {
        if (!hasCameraPermission) {
            openAppSettings(context)
        } else if (!isAccessibilityEnabled) {
            openAccessibilitySettings(context)
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = BgBlack
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top bar: title left, status indicator right
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "BlinkScroll",
                    color = TextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Medium,
                    fontFamily = FontFamily.SansSerif,
                    letterSpacing = (-0.2).sp
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (isServiceRunning) StatusGreen else BorderDark)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isServiceRunning) "Aktif" else "Nonaktif",
                        color = if (isServiceRunning) TextPrimary else TextSecondary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Normal,
                        fontFamily = FontFamily.SansSerif
                    )
                }
            }

            // Center: main circular toggle button + optional permission hint line
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Button(
                    onClick = onToggleClick,
                    shape = CircleShape,
                    modifier = Modifier.size(196.dp),
                    elevation = ButtonDefaults.buttonElevation(
                        defaultElevation = 0.dp,
                        pressedElevation = 0.dp,
                        focusedElevation = 0.dp,
                        hoveredElevation = 0.dp
                    ),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isServiceRunning) SurfaceDark else TextPrimary,
                        contentColor = if (isServiceRunning) TextPrimary else BgBlack
                    ),
                    border = if (isServiceRunning) BorderStroke(1.dp, TextPrimary) else null
                ) {
                    Text(
                        text = if (isServiceRunning) "Hentikan" else "Mulai",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Medium,
                        fontFamily = FontFamily.SansSerif,
                        letterSpacing = 0.2.sp
                    )
                }

                Spacer(modifier = Modifier.height(20.dp))

                if (missingPermissionText != null) {
                    Text(
                        text = missingPermissionText,
                        color = TextSecondary,
                        fontSize = 13.sp,
                        fontFamily = FontFamily.SansSerif,
                        textDecoration = TextDecoration.Underline,
                        modifier = Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onPermissionHintClick
                        )
                    )
                } else {
                    Spacer(modifier = Modifier.height(18.dp))
                }
            }

            // Bottom: 3 slim sliders
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = SurfaceDark,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, BorderDark),
                shadowElevation = 0.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    SettingSliderItem(
                        label = "Sensitivitas Kedipan",
                        valueText = String.format(Locale.US, "%.2f", sensitivity),
                        value = sensitivity,
                        valueRange = PrefsManager.MIN_SENSITIVITY..PrefsManager.MAX_SENSITIVITY,
                        onValueChange = { raw ->
                            val snapped = (raw * 100f).roundToInt() / 100f
                            sensitivity = snapped
                            prefsManager.sensitivity = snapped
                        }
                    )

                    HorizontalDivider(thickness = 1.dp, color = BorderDark)

                    SettingSliderItem(
                        label = "Durasi Kedip",
                        valueText = "${holdDurationMs}ms",
                        value = holdDurationMs.toFloat(),
                        valueRange = PrefsManager.MIN_HOLD_DURATION_MS.toFloat()..PrefsManager.MAX_HOLD_DURATION_MS.toFloat(),
                        onValueChange = { raw ->
                            val snapped = ((raw / 10f).roundToLong() * 10L)
                                .coerceIn(PrefsManager.MIN_HOLD_DURATION_MS, PrefsManager.MAX_HOLD_DURATION_MS)
                            holdDurationMs = snapped
                            prefsManager.holdDurationMs = snapped
                        }
                    )

                    HorizontalDivider(thickness = 1.dp, color = BorderDark)

                    SettingSliderItem(
                        label = "Jeda / Cooldown",
                        valueText = "${cooldownMs}ms",
                        value = cooldownMs.toFloat(),
                        valueRange = PrefsManager.MIN_COOLDOWN_MS.toFloat()..PrefsManager.MAX_COOLDOWN_MS.toFloat(),
                        onValueChange = { raw ->
                            val snapped = ((raw / 50f).roundToLong() * 50L)
                                .coerceIn(PrefsManager.MIN_COOLDOWN_MS, PrefsManager.MAX_COOLDOWN_MS)
                            cooldownMs = snapped
                            prefsManager.cooldownMs = snapped
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingSliderItem(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                color = TextPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Normal,
                fontFamily = FontFamily.SansSerif
            )
            Text(
                text = valueText,
                style = TextStyle(
                    color = TextSecondary,
                    fontSize = 13.sp,
                    fontFamily = FontFamily.SansSerif,
                    fontFeatureSettings = "tnum"
                )
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp),
            colors = SliderDefaults.colors(
                thumbColor = TextPrimary,
                activeTrackColor = TextPrimary,
                inactiveTrackColor = BorderDark,
                activeTickColor = Color.Transparent,
                inactiveTickColor = Color.Transparent
            )
        )
    }
}

private fun hasCameraPermission(context: Context): Boolean {
    return ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.CAMERA
    ) == PackageManager.PERMISSION_GRANTED
}

private fun isAccessibilityServiceEnabled(context: Context): Boolean {
    if (AutoScrollAccessibilityService.isConnected()) {
        return true
    }

    val expectedComponent = ComponentName(context, AutoScrollAccessibilityService::class.java)
    val enabledServices = Settings.Secure.getString(
        context.contentResolver,
        Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
    ) ?: return false

    val splitter = TextUtils.SimpleStringSplitter(':')
    splitter.setString(enabledServices)
    while (splitter.hasNext()) {
        val componentString = splitter.next()
        val enabledComponent = ComponentName.unflattenFromString(componentString)
        if (enabledComponent == expectedComponent) {
            return true
        }
    }
    return false
}

private fun openAccessibilitySettings(context: Context) {
    val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK
    }
    context.startActivity(intent)
}

private fun openAppSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
        data = Uri.fromParts("package", context.packageName, null)
        flags = Intent.FLAG_ACTIVITY_NEW_TASK
    }
    context.startActivity(intent)
}
