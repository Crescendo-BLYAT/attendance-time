package com.attendancetime.app

import android.app.Application
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class App : Application() {
    val repo by lazy { Repo(this) }
    val faces by lazy { Faces { assets.open(it).use { s -> s.readBytes() } } }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as App
        lifecycleScope.launch {
            if (!app.repo.state.value.loaded) app.repo.load()
            launch(Dispatchers.Default) { app.faces.warmUp() }
        }
        setContent { AppTheme { Root(app.repo, app.faces) } }
    }

    override fun onStart() { super.onStart(); (application as App).repo.start() }
    override fun onStop() { super.onStop(); (application as App).repo.stop() }
}
