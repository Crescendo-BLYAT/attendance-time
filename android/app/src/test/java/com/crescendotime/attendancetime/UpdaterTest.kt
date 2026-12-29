package com.crescendotime.attendancetime

import com.crescendotime.attendancetime.update.Updater
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread
import java.security.MessageDigest

@RunWith(RobolectricTestRunner::class)
class UpdaterTest {
    @Test fun notesOfTheMissedVersions() {
        val log = "# Changelog\n\n## Unreleased\n- no\n\n## 9.2.0 - 2027-01-02\n\n- **New** thing\n### Sub\ntext\n\n## 9.1.0 - 2027-01-01\n- old\n\n## 9.0.0 - 2026-12-30\n- older\n"
        val n = Updater.notes(log, "9.0.0", "v9.2.0")
        assertEquals(listOf("9.2.0", "9.1.0"), n.map { it.version })
        assertEquals("2027-01-02", n[0].date)
        assertEquals("-# ", n[0].lines.joinToString("") { it.kind.toString() })
    }

    @Test fun findsAndDownloadsTheNewVersion() {
        val c = RuntimeEnvironment.getApplication()
        val apk = ByteArray(300_000) { it.toByte() }
        val sum = MessageDigest.getInstance("SHA-256").digest(apk).joinToString("") { "%02x".format(it) }
        var broken = true
        // A very small web server: enough for one GET at a time.
        val web = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))
        val at = "http://127.0.0.1:${web.localPort}"
        val pages = mutableMapOf<String, () -> ByteArray>()
        fun serve(path: String, body: () -> ByteArray) { pages[path] = body }
        serve("/latest") { """{"tag_name":"v99.0.0","body":"- from the release","assets":[{"name":"AttendanceTime-Setup-99.0.0.exe"},{"name":"AttendanceTime-99.0.0.apk","size":${apk.size},"digest":"sha256:$sum","browser_download_url":"$at/apk"}]}""".toByteArray() }
        serve("/log") { "## 99.0.0 - 2027-01-01\n- hello\n".toByteArray() }
        serve("/apk") { if (broken) apk.copyOf().also { it[5] = 0 } else apk }
        thread {
            while (!web.isClosed) runCatching {
                web.accept().use { x ->
                    val lines = x.getInputStream().bufferedReader()
                    val path = lines.readLine().split(' ')[1].substringBefore('?')
                    while (lines.readLine().orEmpty().isNotEmpty()) {}
                    val body = pages.getValue(path)()
                    x.getOutputStream().apply { write("HTTP/1.1 200 OK\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray()); write(body); flush() }
                }
            }
        }
        try {
            Updater.latest = "$at/latest"; Updater.changelog = "$at/log?%s"
            fun until(p: Updater.Phase) { val end = System.currentTimeMillis() + 10_000; while (Updater.state.phase != p && System.currentTimeMillis() < end) Thread.sleep(10); assertEquals(p, Updater.state.phase) }
            Updater.open(c); until(Updater.Phase.IDLE)
            assertEquals("hello", Updater.state.notes.single().lines.single().text)
            Updater.press(c); until(Updater.Phase.IDLE) // damaged on the way
            Thread.sleep(200); assertEquals(true, Updater.state.error != null)
            broken = false
            Updater.press(c); until(Updater.Phase.READY)
            // Android has not been told yet that this app may install.
            assertEquals(false, Updater.press(c))
            assertEquals(Updater.Phase.READY, Updater.state.phase)
        } finally { web.close() }
    }
}
