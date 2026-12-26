package com.attendancetime.app

import android.app.Application
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Bundle
import android.util.Log
import android.view.Display
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.camera.camera2.Camera2Config
import androidx.camera.core.CameraXConfig
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class App : Application(), CameraXConfig.Provider {
    override fun onCreate() { super.onCreate(); repo }
    override fun getCameraXConfig() = CameraXConfig.Builder.fromConfig(Camera2Config.defaultConfig()).setMinimumLoggingLevel(if (Debug.on) Log.DEBUG else Log.ERROR).build()
    val repo by lazy { Repo(this) }
    val faces by lazy { Faces { assets.open(it).use { s -> s.readBytes() } } }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        orient()
        val app = application as App
        lifecycleScope.launch {
            if (!app.repo.state.value.loaded) app.repo.load()
            launch(Dispatchers.Default) { app.faces.warmUp() }
        }
        setContent { AppTheme { Root(app.repo, app.faces) } }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        enableEdgeToEdge() // light or dark may have changed
        orient()
    }

    /** Upright on a phone. A window on DeX, in split screen or on a large screen takes any shape. */
    private fun orient() {
        @Suppress("DEPRECATION") val elsewhere = windowManager.defaultDisplay.displayId != Display.DEFAULT_DISPLAY
        val free = elsewhere || isInMultiWindowMode || resources.configuration.smallestScreenWidthDp >= 600
        requestedOrientation = if (free) ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    }

    override fun onStart() { super.onStart(); (application as App).repo.run { start(); watchUpdates() } }
    override fun onStop() { super.onStop(); (application as App).repo.stop() }
}
