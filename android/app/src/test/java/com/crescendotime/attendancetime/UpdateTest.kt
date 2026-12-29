package com.crescendotime.attendancetime

import com.crescendotime.attendancetime.update.Updater
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class UpdateTest {
    @Test fun versions() {
        assertTrue(Updater.later("v1.11.0", "1.10.0"))
        assertTrue(Updater.later("v2.0.0", "1.10.0"))
        assertFalse(Updater.later("v1.10.0", "1.10.0"))
        assertFalse(Updater.later("v1.9.3", "1.10.0"))
        assertFalse(Updater.later("v1.8.0-1", "1.8.0"))
        assertFalse(Updater.later("nightly", "1.10.0"))
    }

    @Test fun onlyWhenThePhoneAppIsAttached() {
        fun release(vararg files: String) = Update.read("""{"tag_name":"v1.11.0","assets":[${files.joinToString { "{\"name\":\"$it\"}" }}]}""")
        assertNull(Update.newer(release(), "1.10.0"))
        assertNull(Update.newer(release("AttendanceTime-Setup-1.11.0.exe"), "1.10.0"))
        assertEquals("1.11.0", Update.newer(release("AttendanceTime-1.11.0.apk"), "1.10.0"))
        assertNull(Update.newer(release("AttendanceTime-1.11.0.apk"), "1.11.0"))
    }
}
