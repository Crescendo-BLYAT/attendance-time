package com.crescendotime.attendancetime

import android.util.Log
import java.io.File
import java.time.LocalDateTime

/** Writes nothing at all unless it is switched on in the app. Never put names or face data in it. */
object Debug {
    @Volatile var file: File? = null
        private set
    val on get() = file != null

    fun set(f: File, on: Boolean) = synchronized(this) { file = if (on) f else null; if (!on) f.delete(); Unit }

    fun log(text: () -> String) {
        if (file == null) return
        synchronized(this) {
            val f = file ?: return
            val t = text()
            Log.d("AttendanceTime", t)
            runCatching { if (f.length() > 1 shl 19) f.delete(); f.appendText("${LocalDateTime.now()} $t\n") }
        }
    }
}
