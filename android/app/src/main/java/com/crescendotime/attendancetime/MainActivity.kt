package com.crescendotime.attendancetime

import com.crescendotime.attendancetime.update.Updater
import android.app.Application
import android.os.Bundle
import android.util.Log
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
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val app = application as App
        Updater.tidy(this)
        lifecycleScope.launch {
            if (!app.repo.state.value.loaded) app.repo.load()
            launch(Dispatchers.Default) { app.faces.warmUp() }
        }
        setContent { AppTheme { Root(app.repo, app.faces) } }
    }

    override fun onStart() { super.onStart(); (application as App).repo.run { start(); watchUpdates() } }
    override fun onStop() { super.onStop(); (application as App).repo.stop() }
    override fun onResume() { super.onResume(); Updater.resumed(this) }
    override fun onPause() { super.onPause(); Updater.paused() }
}
