package com.roxymayford.roxterm.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.domain.model.ConnectionState
import com.roxymayford.roxterm.service.ButlerReminderNotificationHelper
import com.roxymayford.roxterm.service.RoxTermConnectionService
import com.roxymayford.roxterm.ui.navigation.ActiveRealm
import com.roxymayford.roxterm.ui.navigation.AppDependencies
import com.roxymayford.roxterm.ui.navigation.RoxTermNavHost
import com.roxymayford.roxterm.ui.theme.RoxTermTheme

/**
 * Activity utama edge-to-edge RoxTerm yang mengoordinasikan graf dependensi aplikasi,
 * siklus hidup layanan persisten [RoxTermConnectionService], izin notifikasi & baterai,
 * serta host navigasi penuh antara Dunia Obsidian, Terminal PTY, Browser Localhost, Pengaturan, dan Sandbox.
 */
class MainActivity : ComponentActivity() {

    private lateinit var deps: AppDependencies
    private var hasRequestedNotificationPermission = false

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            SafeLogger.i(TAG, "POST_NOTIFICATIONS granted")
            if (deps.connectionStateMachine.state.value is ConnectionState.Connected) {
                RoxTermConnectionService.startService(this)
            }
        } else {
            SafeLogger.w(TAG, "POST_NOTIFICATIONS denied; FGS runs without visible status bar icon")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        configureDisplayCutoutAndFullscreen(resources.configuration)
        super.onCreate(savedInstanceState)

        deps = AppDependencies.getInstance(applicationContext)
        deps.ensureCoreObserversStarted()

        if (savedInstanceState == null) {
            handleIncomingShareIntent(intent)
            handleButlerNotificationIntent(intent)
        }

        setContent {
            RoxTermTheme {
                RoxTermNavHost(
                    deps = deps,
                    onRequestIgnoreBatteryOptimizations = ::requestIgnoreBatteryOptimizations,
                    onRequestNotificationPermission = ::requestNotificationPermissionIfNeeded,
                    onOpenAppDetailsSettings = ::openAppDetailsSettings
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingShareIntent(intent)
        handleButlerNotificationIntent(intent)
    }

    private fun handleButlerNotificationIntent(incoming: Intent?) {
        if (incoming == null) return
        if (incoming.getBooleanExtra(ButlerReminderNotificationHelper.EXTRA_OPEN_BUTLER, false)) {
            incoming.removeExtra(ButlerReminderNotificationHelper.EXTRA_OPEN_BUTLER)
            deps.requestOpenButler()
        }
    }

    private fun handleIncomingShareIntent(incoming: Intent?) {
        if (incoming == null) return
        val action = incoming.action
        if (action != Intent.ACTION_SEND && action != Intent.ACTION_SEND_MULTIPLE) return

        val extracted = linkedSetOf<Uri>()
        if (action == Intent.ACTION_SEND) {
            val singleUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                incoming.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                incoming.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri
            }
            if (singleUri != null) {
                extracted.add(singleUri)
            }
        } else {
            val multiUris = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                incoming.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                incoming.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)
            }
            if (!multiUris.isNullOrEmpty()) {
                for (uri in multiUris) {
                    extracted.add(uri)
                }
            }
        }

        val clipData = incoming.clipData
        if (clipData != null) {
            for (i in 0 until clipData.itemCount) {
                val clipUri = clipData.getItemAt(i).uri
                if (clipUri != null) {
                    extracted.add(clipUri)
                }
            }
        }

        val sharedText = incoming.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
        if (extracted.isNotEmpty()) {
            SafeLogger.i(TAG, "Received incoming share sheet intent action=$action uriCount=${extracted.size}")
            deps.ingestIncomingShareUris(
                uris = extracted.toList(),
                suggestedCaption = sharedText
            )
            // Netralkan action intent agar tidak diproses ulang saat rekreasi Activity.
            incoming.action = Intent.ACTION_MAIN
        }
    }

    override fun onStart() {
        super.onStart()
        deps.onAppForeground()
        if (deps.activeRealm.value != ActiveRealm.MIDGARD_KERNEL &&
            deps.connectionStateMachine.state.value is ConnectionState.Connected &&
            !RoxTermConnectionService.isRunning.value
        ) {
            RoxTermConnectionService.startService(this)
        }
    }

    override fun onResume() {
        super.onResume()
        configureDisplayCutoutAndFullscreen(resources.configuration)
        deps.refreshBatteryOptimizationState()
        deps.refreshMidgardMemoryStatus()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        configureDisplayCutoutAndFullscreen(newConfig)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            configureDisplayCutoutAndFullscreen(resources.configuration)
        }
    }

    /**
     * Mengaktifkan mode layar penuh imersif 100% saat orientasi **Landscape** (menyembunyikan status bar
     * dan navigation bar serta memperluas kanvas melewati notch/cutout), lalu memulihkan bar sistem di Portrait.
     */
    private fun configureDisplayCutoutAndFullscreen(config: Configuration) {
        val isLandscape = config.orientation == Configuration.ORIENTATION_LANDSCAPE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = if (isLandscape) {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                } else {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        val insetsController = WindowCompat.getInsetsController(window, window.decorView)
        if (isLandscape) {
            insetsController.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            insetsController.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            insetsController.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    override fun onStop() {
        deps.onAppBackground(isChangingConfigurations = isChangingConfigurations)
        super.onStop()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::deps.isInitialized) {
            deps.refreshMidgardMemoryStatus(trimLevel = level)
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !hasRequestedNotificationPermission &&
            !RoxTermConnectionService.hasNotificationPermission(this)
        ) {
            hasRequestedNotificationPermission = true
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    @SuppressLint("BatteryLife")
    private fun requestIgnoreBatteryOptimizations() {
        val packageUri = Uri.parse("package:$packageName")
        val directIntent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, packageUri)
        try {
            startActivity(directIntent)
        } catch (e: ActivityNotFoundException) {
            SafeLogger.w(TAG, "Direct battery optimization dialog unavailable; opening settings list", e)
            runCatching {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        } catch (e: SecurityException) {
            SafeLogger.w(TAG, "SecurityException requesting battery optimization exemption", e)
            runCatching {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        }
    }

    private fun openAppDetailsSettings() {
        val detailsIntent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:$packageName")
        )
        runCatching {
            startActivity(detailsIntent)
        }.onFailure { err ->
            SafeLogger.w(TAG, "Unable to open application details settings", err)
        }
    }

    companion object {
        private const val TAG = "MainActivity"
    }
}
