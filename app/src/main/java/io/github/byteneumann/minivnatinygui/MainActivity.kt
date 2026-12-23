package io.github.byteneumann.minivnatinygui

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.view.OrientationEventListener
import android.view.Surface
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.minivna.tiny.storage.VnaThemeMode
import com.minivna.tiny.ui.MiniVnaTinyApp
import com.minivna.tiny.ui.theme.VnaTheme
import com.minivna.tiny.viewmodel.LandscapeSide
import com.minivna.tiny.viewmodel.OrientationRestoreTracker
import com.minivna.tiny.viewmodel.VnaViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: VnaViewModel by viewModels()

    private val keyguardManager: KeyguardManager by lazy {
        getSystemService(KEYGUARD_SERVICE) as KeyguardManager
    }
    private val powerManager: PowerManager by lazy {
        getSystemService(POWER_SERVICE) as PowerManager
    }

    private var orientationListener: OrientationEventListener? = null
    private var screenStateReceiverRegistered = false

    private val screenStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    viewModel.orientationTracker.onScreenLocked()
                }
                Intent.ACTION_USER_PRESENT -> {
                    maybeRestoreLandscapeAfterUnlock()
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enableEdgeToEdge()
        viewModel.onUsbIntent(intent)
        registerScreenStateReceiver()
        initOrientationListener()
        setContent {
            val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
            val isDark = themeMode == VnaThemeMode.DARK

            DisposableEffect(isDark) {
                val style = if (isDark) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(
                    statusBarStyle = style,
                    navigationBarStyle = style,
                )
                onDispose {}
            }

            VnaTheme(darkTheme = isDark) {
                MiniVnaTinyApp(viewModel = viewModel)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        maybeRestoreLandscapeAfterUnlock()
        if (viewModel.orientationTracker.holdingRestoredLandscape) {
            orientationListener?.takeIf { it.canDetectOrientation() }?.enable()
        }
        recordInteractiveOrientationIfUnlocked()
    }

    override fun onPause() {
        super.onPause()
        orientationListener?.disable()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            maybeRestoreLandscapeAfterUnlock()
            recordInteractiveOrientationIfUnlocked()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        recordInteractiveOrientationIfUnlocked(newConfig)
    }

    override fun onStop() {
        super.onStop()
        if (!powerManager.isInteractive || keyguardManager.isKeyguardLocked) {
            viewModel.orientationTracker.onScreenLocked()
        }
    }

    override fun onDestroy() {
        if (screenStateReceiverRegistered) {
            runCatching { unregisterReceiver(screenStateReceiver) }
            screenStateReceiverRegistered = false
        }
        orientationListener?.disable()
        orientationListener = null
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        viewModel.onUsbIntent(intent)
    }

    private fun registerScreenStateReceiver() {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        ContextCompat.registerReceiver(
            this,
            screenStateReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        screenStateReceiverRegistered = true
    }

    private fun initOrientationListener() {
        orientationListener = object : OrientationEventListener(this) {
            override fun onOrientationChanged(orientation: Int) {
                val tracker = viewModel.orientationTracker
                if (!tracker.holdingRestoredLandscape) {
                    disable()
                    return
                }
                val now = SystemClock.elapsedRealtime()
                if (tracker.onSensorAngle(orientation, now)) {
                    requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                    disable()
                } else if (
                    tracker.isPastGracePeriod(now) &&
                    OrientationRestoreTracker.isLandscapeSensorAngle(orientation) &&
                    requestedOrientation != ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                ) {
                    requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                }
            }
        }
    }

    private fun maybeRestoreLandscapeAfterUnlock() {
        if (!powerManager.isInteractive || keyguardManager.isKeyguardLocked) return
        val listener = orientationListener ?: return
        if (!listener.canDetectOrientation()) return
        val side = viewModel.orientationTracker.onUnlocked(SystemClock.elapsedRealtime()) ?: return
        requestedOrientation = when (side) {
            LandscapeSide.REVERSE -> ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE
            LandscapeSide.STANDARD -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        }
        listener.enable()
    }

    private fun recordInteractiveOrientationIfUnlocked(config: Configuration = resources.configuration) {
        if (!powerManager.isInteractive || keyguardManager.isKeyguardLocked) return
        val isLandscape = config.orientation == Configuration.ORIENTATION_LANDSCAPE
        val rotation = currentDisplayRotation()
        val isReverseLandscape = rotation == Surface.ROTATION_270
        viewModel.orientationTracker.onInteractiveOrientation(isLandscape, isReverseLandscape)
    }

    private fun currentDisplayRotation(): Int = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        display?.rotation ?: Surface.ROTATION_0
    } else {
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay.rotation
    }
}
