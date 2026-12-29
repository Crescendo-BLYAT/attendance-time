package com.crescendotime.attendancetime.server

import android.content.ActivityNotFoundException
import android.annotation.SuppressLint
import android.app.Activity
import android.app.KeyguardManager
import android.content.ContentValues
import android.content.Intent
import android.content.res.Configuration
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.PowerManager
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
import android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.crescendotime.attendancetime.update.Updater
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/** Shows the server's pages, or in the client app those of the server it helps, behind the tablet's own lock. */
private val SUPPORT = setOf("https://ko-fi.com/coffeetime_with_crescendo", "https://www.reddit.com/r/CrescendoTime/") +
    // Google Play: no PayPal and no way to a download, but the privacy policy
    if (BuildConfig.SELF_UPDATE) setOf("https://paypal.me/CrescendoCoffeeTime", "https://github.com/Crescendo-BLYAT/attendance-time/releases/latest") // the new version warning
    else setOf(PRIVACY)

class MainActivity : Activity() {
    private lateinit var web: WebView
    private lateinit var strip: View // behind the status bar
    private lateinit var cover: LinearLayout
    private lateinit var title: TextView
    private lateinit var words: TextView
    private lateinit var button: Button
    private var shown: String? = null // the page that is loaded
    private var open = false // unlocked
    private var asking: CancellationSignal? = null
    private var leftAt = 0L
    private var away = false // in a file picker or share sheet that this app opened
    private var broken = false // the web view failed twice in a row
    private var sheet: Uri? = null
    private var picking: ValueCallback<Array<Uri>>? = null

    private val night get() = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    private val canLock get() = getSystemService(KeyguardManager::class.java).isDeviceSecure
    private val locked get() = canLock && prefs.getBoolean("lock", true)
    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        build()
        Status.watcher = ::show
        Updater.tidy(this)
        Updater.changed = { tell("update") }
        if (prefs.getBoolean("run", true)) ServerService.start(this)
        // The list of recent apps would show names even when the app is locked.
        if (Build.VERSION.SDK_INT >= 33) {
            setRecentsScreenshotEnabled(!locked)
            if (!isClient && !prefs.getBoolean("asked", false)) { prefs.edit().putBoolean("asked", true).apply(); requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 9) }
        }
        show()
    }

    override fun onResume() { super.onResume(); Updater.resumed(this) }
    override fun onPause() { super.onPause(); Updater.paused() }

    override fun onDestroy() { Status.watcher = null; Updater.changed = null; web.destroy(); super.onDestroy() }

    override fun onStart() {
        super.onStart()
        if (isClient) ServerService.start(this) // Android may have stopped it meanwhile
        // A moment away, such as in a file picker, does not lock.
        val since = SystemClock.elapsedRealtime() - leftAt
        if (leftAt != 0L && since > (if (away) 5 * 60_000 else 10_000)) open = false
        away = false
        show()
        if (locked && !open) unlock()
        web.onResume(); tell("refresh")
    }

    override fun onStop() { super.onStop(); leftAt = SystemClock.elapsedRealtime(); web.onPause() }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (cover.visibility == View.VISIBLE) { moveTaskToBack(true); return }
        web.evaluateJavascript("window.appBack ? appBack() : false") { if (it != "true") moveTaskToBack(true) }
    }

    /** Picks what is on the screen: the pages, or why they are not there. */
    private fun show() {
        val page = Status.page.takeIf { !broken }
        if (page != null && page != shown) { shown = page; web.loadUrl(page) }
        val shut = locked && !open
        web.visibility = if (page != null && !shut) View.VISIBLE else View.INVISIBLE
        cover.visibility = if (web.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        if (web.visibility != View.VISIBLE) black(false)
        else web.evaluateJavascript("window.fold && (dark = null, fold())", null)
        val on = prefs.getBoolean("run", true)
        title.text = when { shut -> "Locked"; !on -> "The server is stopped"; broken -> "The pages cannot be shown"; isClient -> if (Status.problem != null) "The app has a problem" else "Starting"; Status.problem != null -> "The server has a problem"; else -> "Starting the server" }
        words.text = when {
            shut && isClient -> "Unlock to see names and photos."
            shut -> if (on) "The server keeps running. Unlock to see names and photos." else "Unlock to start the server."
            !on -> "Phones keep what they count and send it once the server runs again."
            broken && isClient -> "Update Android System WebView in the Play Store, then try again."
            broken -> "The server keeps running. Update Android System WebView in the Play Store, then try again."
            else -> Status.problem ?: "This takes a few seconds."
        }
        button.visibility = if (shut || !on || broken) View.VISIBLE else View.GONE
        button.text = if (shut) "Unlock" else if (on) "Try again" else "Start"
        button.setOnClickListener { if (locked && !open) { asking?.cancel(); asking = null; unlock() } else if (broken) recreate() else { ServerService.start(this); show() } }
    }

    private fun unlock() {
        if (asking != null) return
        val b = BiometricPrompt.Builder(this).setTitle(applicationInfo.loadLabel(packageManager)).setSubtitle("Unlock to see names and photos").setConfirmationRequired(false)
        if (Build.VERSION.SDK_INT >= 30) b.setAllowedAuthenticators(Authenticators.BIOMETRIC_WEAK or Authenticators.DEVICE_CREDENTIAL)
        else @Suppress("DEPRECATION") b.setDeviceCredentialAllowed(true)
        val stop = CancellationSignal().also { asking = it }
        runCatching {
            b.build().authenticate(stop, mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(r: BiometricPrompt.AuthenticationResult) { asking = null; open = true; leftAt = 0; show() }
                override fun onAuthenticationError(code: Int, text: CharSequence) { if (asking === stop) asking = null }
            })
        }.onFailure { asking = null }
    }

    private fun tell(event: String, data: JSONObject = JSONObject()) = runOnUiThread { if (shown != null) web.evaluateJavascript("window.appEvent && appEvent(${JSONObject.quote(event)}, $data)", null) }
    private fun problem(text: String) = tell("problem", JSONObject().put("text", text))

    /** The colour behind the status bar: black above the neon wall, otherwise the page's own. */
    private fun black(on: Boolean) {
        strip.setBackgroundColor(if (on) Color.BLACK else getColor(R.color.bg))
        if (Build.VERSION.SDK_INT >= 30) window.insetsController?.setSystemBarsAppearance(
            (if (on || night) 0 else APPEARANCE_LIGHT_STATUS_BARS) or (if (night) 0 else APPEARANCE_LIGHT_NAVIGATION_BARS), APPEARANCE_LIGHT_STATUS_BARS or APPEARANCE_LIGHT_NAVIGATION_BARS)
    }

    /** What the page can ask for (window.Tablet in tablet.js). Called on a thread of the web view. */
    private inner class Bridge {
        @JavascriptInterface fun state(): String {
            val c = this@MainActivity
            return JSONObject().put("awake", prefs.getBoolean("awake", true)).put("boot", prefs.getBoolean("boot", true)).put("lock", locked).put("canLock", canLock)
                .put("battery", getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName))
                .put("folder", SecondFolder.name(c)?.let { JSONObject().put("name", it).put("ok", SecondFolder.ok(c)) } ?: JSONObject.NULL).toString()
        }
        @JavascriptInterface fun set(key: String, on: Boolean) {
            if (key !in listOf("awake", "boot", "lock")) return
            prefs.edit().putBoolean(key, on).commit()
            runOnUiThread { if (key == "lock" && Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(!locked); ServerService.refresh(this@MainActivity) }
        }
        @SuppressLint("BatteryLife")
        @JavascriptInterface fun battery() = go(0, Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        @JavascriptInterface fun stop() = runOnUiThread { ServerService.stop(this@MainActivity); shown = null; web.loadUrl("about:blank"); show() }
        @JavascriptInterface fun folder() = go(FOLDER, Intent(Intent.ACTION_OPEN_DOCUMENT_TREE))
        @JavascriptInterface fun noFolder() = SecondFolder.clear(this@MainActivity)
        @JavascriptInterface fun copied() = ServerService.copy(this@MainActivity)
        @JavascriptInterface fun choose() = go(BACKUP, Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"))
        @JavascriptInterface fun forget(name: String) { if (name == File(name).name && FROM in name) File(backups, name).delete() }
        @JavascriptInterface fun sheet(month: String, days: String) { thread { save(month, days) } }
        @JavascriptInterface fun share() {
            val u = sheet ?: return
            go(0, Intent.createChooser(Intent(Intent.ACTION_SEND).setType(XLSX).putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null))
        }
        @JavascriptInterface fun black(on: Boolean) = runOnUiThread { if (web.visibility == View.VISIBLE) this@MainActivity.black(on) }

        // The update page (views.update in tablet.js).
        @JavascriptInterface fun update(): String {
            val u = Updater.state
            val notes = JSONArray(u.notes.map { n -> JSONObject().put("version", n.version).put("date", n.date)
                .put("lines", JSONArray(n.lines.map { JSONArray(listOf(it.kind.toString(), it.text)) })) })
            return JSONObject().put("phase", u.phase.name).put("have", u.have).put("version", u.version).put("size", u.size)
                .put("percent", u.percent).put("error", u.error ?: "").put("notes", notes).toString()
        }
        @JavascriptInterface fun updateOpen() { if (BuildConfig.SELF_UPDATE) Updater.open(this@MainActivity) }
        @JavascriptInterface fun updateWatch(on: Boolean) { Updater.watching = on }
        @JavascriptInterface fun updatePress(): Boolean = !BuildConfig.SELF_UPDATE || Updater.press(this@MainActivity)
        @JavascriptInterface fun updateAllow() = go(0, Updater.allow(this@MainActivity))
    }

    private fun go(code: Int, i: Intent) = runOnUiThread {
        away = true
        @Suppress("DEPRECATION")
        try { if (code == 0) startActivity(i) else startActivityForResult(i, code) } catch (_: Exception) { away = false; picking?.onReceiveValue(null); picking = null; problem("This tablet has no app for that") }
    }

    private val backups get() = File(dataFolder, "backups")

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        if (code == PICK) {
            // Several files come back as clip data, which parseResult does not read.
            val many = data?.clipData?.takeIf { result == RESULT_OK }?.let { c -> Array(c.itemCount) { c.getItemAt(it).uri } }
            picking?.onReceiveValue(many ?: WebChromeClient.FileChooserParams.parseResult(result, data)); picking = null; return
        }
        val u = data?.data ?: return
        if (result != RESULT_OK) return
        thread {
            if (code == FOLDER) {
                runCatching { SecondFolder.set(this, u); SecondFolder.copy(this) }.onFailure { problem("That folder cannot be used") }
                tell("refresh")
            } else if (code == BACKUP) bring(u)
        }
    }

    /** Takes a backup file in, for the page to ask for its code and restore it. */
    private fun bring(u: Uri) {
        val from = runCatching { contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } }.getOrNull().orEmpty()
        val ext = listOf(".attbak", ".db").firstOrNull { from.endsWith(it, true) } ?: return problem("Choose a backup file. Its name ends in .attbak")
        val f = File(backups.apply { mkdirs() }, SimpleDateFormat("yyyy-MM-dd HH.mm.ss.SSS", Locale.ROOT).format(Date()) + FROM + ext)
        try {
            contentResolver.openInputStream(u)!!.use { i -> f.outputStream().use { i.copyTo(it) } }
            tell("chosen", JSONObject().put("name", f.name))
        } catch (_: Exception) { f.delete(); problem("That file could not be read") }
    }

    /** Saves the month's Excel file in Downloads: every date, or only the chosen [days] such as "6,13". */
    private fun save(month: String, days: String) {
        val page = shown ?: return
        try {
            require(Regex("\\d{4}-\\d{2}").matches(month) && Regex("[0-9,]*").matches(days))
            val file = "Attendance $month" + (if (days.isEmpty()) "" else " chosen days") + ".xlsx"
            val c = URL(page.substringBefore("/tablet#") + "/a/sheet?month=$month&days=$days").openConnection(Proxy.NO_PROXY) as HttpURLConnection
            c.setRequestProperty("X-Token", page.substringAfter('#'))
            val bytes = c.inputStream.use { it.readBytes() }
            val v = ContentValues().apply { put(MediaStore.Downloads.DISPLAY_NAME, file); put(MediaStore.Downloads.MIME_TYPE, XLSX); put(MediaStore.Downloads.IS_PENDING, 1) }
            val u = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v)!!
            contentResolver.openOutputStream(u)!!.use { it.write(bytes) }
            contentResolver.update(u, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
            sheet = u
            val name = contentResolver.query(u, arrayOf(MediaStore.Downloads.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
            tell("saved", JSONObject().put("name", name ?: file))
        } catch (_: Exception) { problem("The file could not be saved") }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun build() {
        val bg = getColor(R.color.bg); val text = if (night) Color.WHITE else Color.rgb(20, 20, 28); val sub = if (night) Color.rgb(165, 166, 179) else Color.rgb(95, 96, 110)
        web = WebView(this).apply {
            setBackgroundColor(bg)
            settings.javaScriptEnabled = true; settings.domStorageEnabled = true; settings.allowFileAccess = false; settings.allowContentAccess = false; settings.textZoom = 100
            overScrollMode = View.OVER_SCROLL_NEVER
            addJavascriptInterface(Bridge(), "Tablet")
            webViewClient = object : WebViewClient() {
                // Nothing but the server's own page may load next to the bridge.
                // The support and update links open in the tablet's own browser.
                override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                    if (r.url.toString() in SUPPORT && r.hasGesture()) {
                        try { startActivity(Intent(Intent.ACTION_VIEW, r.url)) } catch (_: ActivityNotFoundException) { problem("No app here can open ${r.url}") }
                        return true
                    }
                    return shown?.let { !r.url.toString().startsWith(it.substringBefore("/tablet") + "/") } ?: true
                }
                override fun onPageFinished(v: WebView, url: String) { if (!BuildConfig.SELF_UPDATE) v.evaluateJavascript(playScript(this@MainActivity), null) }
                override fun onRenderProcessGone(v: WebView, d: RenderProcessGoneDetail): Boolean {
                    // Android stops it to free memory at times. If it fails again at once, do not go round in circles.
                    val now = SystemClock.elapsedRealtime()
                    if (now - goneAt > 60_000) { goneAt = now; recreate() } else { broken = true; show() }
                    return true
                }
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            // A file field on a page, such as for a photo.
            override fun onShowFileChooser(v: WebView, back: ValueCallback<Array<Uri>>, p: FileChooserParams): Boolean {
                picking?.onReceiveValue(null); picking = back
                // createIntent leaves this out, and the picker would only let one file be chosen.
                go(PICK, p.createIntent().putExtra(Intent.EXTRA_ALLOW_MULTIPLE, p.mode == FileChooserParams.MODE_OPEN_MULTIPLE)); return true
            }
        }
        val type = resources.getFont(R.font.inter)
        fun label(size: Float, color: Int) = TextView(this).apply { typeface = type; setTextSize(TypedValue.COMPLEX_UNIT_SP, size); setTextColor(color); gravity = Gravity.CENTER }
        title = label(26f, text).apply { fontVariationSettings = "'wght' 700" }
        words = label(16f, sub)
        button = Button(this).apply {
            typeface = type; isAllCaps = false; setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f); setTextColor(Color.WHITE); fontVariationSettings = "'wght' 700"; stateListAnimator = null
            val shape = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(Color.rgb(20, 189, 240), Color.rgb(40, 102, 255))).apply { cornerRadius = dp(27).toFloat() }
            background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), shape, null)
        }
        cover = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setBackgroundColor(bg)
            addView(ImageView(context).apply { setImageResource(R.drawable.wall); clipToOutline = true; background = GradientDrawable().apply { cornerRadius = dp(40).toFloat() } }, LinearLayout.LayoutParams(dp(260), dp(260)))
            addView(title, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(28) })
            addView(words, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(8); leftMargin = dp(24); rightMargin = dp(24) })
            addView(button, LinearLayout.LayoutParams(dp(220), dp(54)).apply { topMargin = dp(26) })
        }
        strip = View(this)
        val body = FrameLayout(this).apply { addView(web); addView(cover) }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(bg); addView(strip, LinearLayout.LayoutParams(-1, 0)); addView(body, LinearLayout.LayoutParams(-1, 0, 1f)) }
        setContentView(root)
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            @Suppress("DEPRECATION") if (Build.VERSION.SDK_INT < 35) { window.statusBarColor = Color.TRANSPARENT; window.navigationBarColor = Color.TRANSPARENT }
            root.setOnApplyWindowInsetsListener { v, i ->
                val b = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()); val keys = i.getInsets(WindowInsets.Type.ime())
                strip.layoutParams = strip.layoutParams.apply { height = b.top }
                v.setPadding(b.left, 0, b.right, maxOf(b.bottom, keys.bottom))
                WindowInsets.CONSUMED
            }
        }
        black(false)
    }

    private companion object {
        var goneAt = -60_001L
        const val FOLDER = 1
        const val BACKUP = 2
        const val PICK = 3
        const val FROM = " from file"
        const val XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    }
}
