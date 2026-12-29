package com.crescendotime.attendancetime

import javax.net.ssl.SSLSocketFactory
import java.net.Socket
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

/** Unknown-K7-01, where K7 says which phone added them. Older names have no code. */
private val UNKNOWN = Regex("Unknown(-[A-Z][A-Z0-9]{1,2})?(-\\d+)?")

data class Person(val id: String, val name: String, val birthday: String, val gender: String, val status: String, val faces: List<FloatArray>, val hasPhoto: Boolean = false,
    /** Tells people of the same name apart. 0 until the server has given one. */
    val num: Long = 0, val was: List<Long> = emptyList()) {
    /** Added by the camera and not named yet. */
    val unknown get() = name.matches(UNKNOWN)
    /** The number as it is written, such as AT-00001. */
    val pid get() = if (num > 0) showNumber(num) else ""
    /** Whether a search finds this person: by part of the name, or by their number, old ones too. */
    fun finds(q: String): Boolean {
        val t = q.trim()
        val n = Regex("(?:at)?[- ]?0*(\\d+)", RegexOption.IGNORE_CASE).matchEntire(t)?.groupValues?.get(1)?.toLongOrNull()
        return name.contains(t, true) || n != null && (n == num || n in was)
    }
}
fun showNumber(n: Long) = "AT-" + n.toString().padStart(5, '0')
data class Session(val id: String, val date: String, val start: Int, val end: Int, val room: String, val closed: Boolean, val count: Int,
    /** Opened again by hand on the server: it counts until the session is ended once more. */
    val reopened: Boolean = false) {
    /** Begun without the PC, which has not heard of it yet. */
    val local get() = id.startsWith(Repo.LOCAL)
}
/** A room the server offers, with the emoji it chose for it. */
data class Room(val name: String, val icon: String)
/** What the server set for counting: its rooms, a date (empty for today) and a time frame. */
data class Plan(val rooms: List<Room> = emptyList(), val day: String = "", val from: Int = 480, val till: Int = 600)
data class Mark(val person: String, val present: Boolean, val at: Long, val device: String, val manual: Boolean)
data class Link(val host: String, val port: Int, val print: String, val token: String, val phone: String, val server: String)

class ServerError(val code: Int, message: String, val body: JSONObject) : IOException(message)

fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

/** What the QR code on the PC holds. */
data class PairCode(val hosts: List<String>, val port: Int, val print: String?, val code: String) {
    companion object {
        fun read(text: String): PairCode? = runCatching {
            val u = URI(text)
            if (u.scheme != "attend" || u.host != "pair") return null
            val q = u.rawQuery.split('&').associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), "UTF-8") }
            PairCode(q["h"]!!.split(',').filter { it.isNotBlank() }, q["p"]!!.toInt(), q["f"]!!.also { require(it.length == 64) }, q["c"]!!)
        }.getOrNull()
    }
}

/** One open line to the server, which can be cut from another thread to end the wait on it. */
class OpenLine {
    private var c: HttpsURLConnection? = null
    private var socket: Socket? = null
    var cut = false
        @Synchronized get
        private set
    @Synchronized fun hold(it: HttpsURLConnection) { if (cut) throw IOException("The line was cut"); c = it }
    @Synchronized fun hold(it: Socket) { socket = it }
    fun cut() {
        // The socket goes first: that ends a wait on a silent line, which disconnect() does not do everywhere.
        synchronized(this) { cut = true; socket }?.let { runCatching { it.close() } }
        synchronized(this) { c }?.let { runCatching { it.disconnect() } }
    }
}

/** Hands [line] the connection under the encryption, so it can be closed from outside. */
private class Tapped(private val f: SSLSocketFactory, private val line: OpenLine) : SSLSocketFactory() {
    override fun getDefaultCipherSuites(): Array<String> = f.defaultCipherSuites
    override fun getSupportedCipherSuites(): Array<String> = f.supportedCipherSuites
    override fun createSocket(s: Socket, host: String, port: Int, autoClose: Boolean): Socket { line.hold(s); return f.createSocket(s, host, port, autoClose) }
    override fun createSocket(): Socket = f.createSocket().also { line.hold(it) }
    override fun createSocket(host: String, port: Int): Socket = f.createSocket(host, port).also { line.hold(it) }
    override fun createSocket(host: String, port: Int, local: InetAddress, localPort: Int): Socket = f.createSocket(host, port, local, localPort).also { line.hold(it) }
    override fun createSocket(host: InetAddress, port: Int): Socket = f.createSocket(host, port).also { line.hold(it) }
    override fun createSocket(host: InetAddress, port: Int, local: InetAddress, localPort: Int): Socket = f.createSocket(host, port, local, localPort).also { line.hold(it) }
}

/** Talks to one server and accepts only the certificate it was paired with. */
class Api(private val host: String, private val port: Int, private val print: String?, private val token: String?) {
    var seenPrint: String? = null
        private set

    private val ssl = SSLContext.getInstance("TLS").apply {
        init(null, arrayOf(object : X509TrustManager {
            override fun checkClientTrusted(c: Array<X509Certificate>, a: String) = throw CertificateException()
            override fun checkServerTrusted(c: Array<X509Certificate>, a: String) {
                val p = hex(MessageDigest.getInstance("SHA-256").digest(c[0].encoded))
                if (print != null && p != print) throw CertificateException("not the paired server")
                seenPrint = p // without a print (typed code) the pairing proof below checks it
            }
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }), SecureRandom())
    }.socketFactory

    private fun open(path: String, data: JSONObject?, readMs: Int, line: OpenLine? = null): HttpsURLConnection {
        val c = URL("https", host, port, path).openConnection(java.net.Proxy.NO_PROXY) as HttpsURLConnection
        c.sslSocketFactory = if (line == null) ssl else Tapped(ssl, line)
        c.setHostnameVerifier { _, _ -> true } // the certificate itself is checked above
        c.connectTimeout = 3000
        c.readTimeout = readMs
        c.instanceFollowRedirects = false
        if (token != null) c.setRequestProperty("Authorization", "Bearer $token")
        if (data != null) {
            c.requestMethod = "POST"
            c.doOutput = true
            c.outputStream.use { it.write(data.toString().toByteArray()) }
        }
        return c
    }

    private fun check(c: HttpsURLConnection) {
        val code = c.responseCode
        if (code != 200) {
            val j = runCatching { JSONObject(c.errorStream.use { it.readBytes() }.decodeToString()) }.getOrDefault(JSONObject())
            throw ServerError(code, j.optString("error").ifEmpty { "The server answered with error $code" }, j)
        }
    }

    fun bytes(path: String, data: JSONObject? = null, readMs: Int = 15000): ByteArray {
        val c = open(path, data, readMs)
        check(c)
        return c.inputStream.use { it.readBytes() }
    }

    /**
     * Keeps a call open and hands [said] each thing the server pushes down it. Returns when
     * the server ends it, and fails when nothing at all, not even the empty line it sends
     * now and then, came for [quietMs].
     */
    fun listen(path: String, line: OpenLine, quietMs: Int, beat: (every: Int?) -> Unit, said: (JSONObject) -> Unit) {
        val c = open(path, null, quietMs, line)
        line.hold(c)
        try {
            check(c)
            val every = c.getHeaderField("X-Beat")?.toIntOrNull() // older servers do not say
            beat(every)
            c.inputStream.bufferedReader().forEachLine { beat(every); if (it.isNotEmpty()) said(JSONObject(it)) }
        } finally { c.disconnect() }
    }

    fun json(path: String, data: JSONObject? = null, readMs: Int = 15000) = JSONObject(bytes(path, data, readMs).decodeToString())

    companion object {
        private fun proof(code: String, who: String, nonce: String, print: String): String =
            hex(Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(code.toByteArray(), "HmacSHA256")); doFinal("$who|$nonce|$print".toByteArray()) })

        fun cleanCode(s: String) = s.uppercase().filter { it.isLetterOrDigit() }.replace('O', '8').replace('I', '9').replace('0', '8').replace('1', '9')

        /** Both sides prove they know the code on the PC's screen, tied to this exact certificate. */
        fun pair(p: PairCode, phone: String): Link {
            var last: IOException = IOException("Cannot reach the PC. Check that both are on the same Wi-Fi.")
            for (h in p.hosts) {
                try {
                    val api = Api(h, p.port, p.print, null)
                    // First contact only reads the certificate; nothing secret is sent yet.
                    try { api.json("/v1/sync") } catch (_: ServerError) {}
                    val print = p.print ?: api.seenPrint ?: continue
                    val nonce = hex(ByteArray(16).also { SecureRandom().nextBytes(it) })
                    val r = Api(h, p.port, print, null).json("/v1/pair", JSONObject().put("nonce", nonce).put("proof", proof(p.code, "phone", nonce, print)).put("name", phone))
                    if (r.getString("proof") != proof(p.code, "server", nonce, print)) throw IOException("That is not the PC showing the code.")
                    return Link(h, p.port, print, r.getString("token"), r.getString("deviceName"), r.getString("serverName"))
                } catch (e: ServerError) { throw e } catch (e: IOException) { if (e.message?.startsWith("That is not") == true) throw e; last = IOException("Cannot reach the PC. Check that both are on the same Wi-Fi.", e) }
            }
            throw last
        }

        /** Asks the network where the server is. id "*" finds any PC that is showing a pairing code. */
        fun find(id: String, ms: Int = 1500): Pair<String, Int>? = runCatching {
            DatagramSocket().use { s ->
                s.broadcast = true
                val q = "ATTEND? $id".toByteArray()
                val to = NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }.flatMap { it.interfaceAddresses }.mapNotNull { it.broadcast } + InetAddress.getByName("255.255.255.255")
                for (a in to.distinct()) runCatching { s.send(DatagramPacket(q, q.size, a, 8788)) }
                val until = System.nanoTime() + ms * 1_000_000L
                while (true) {
                    val left = ((until - System.nanoTime()) / 1_000_000L).toInt()
                    if (left <= 0) return null
                    s.soTimeout = left
                    val b = DatagramPacket(ByteArray(512), 512)
                    s.receive(b)
                    val j = JSONObject(String(b.data, 0, b.length))
                    if (id == "*" || j.getString("id") == id) return b.address.hostAddress!! to j.getInt("port")
                }
                @Suppress("UNREACHABLE_CODE") null
            }
        }.getOrNull()
    }
}

fun JSONObject.person() = Person(getString("id"), getString("name"), optString("birthday"), optString("gender"), getString("status"),
    optJSONArray("faces")?.let { a -> List(a.length()) { a.getJSONArray(it).floats() } } ?: emptyList(), optBoolean("hasPhoto"),
    optLong("num"), optJSONArray("was")?.let { a -> List(a.length()) { a.getLong(it) } } ?: emptyList())
fun JSONObject.session() = Session(getString("id"), getString("date"), getInt("start"), getInt("end"), optString("room"), optBoolean("closed"), optInt("count"), optBoolean("reopened"))
fun Plan.json() = JSONObject().put("rooms", JSONArray().also { a -> rooms.forEach { a.put(JSONObject().put("name", it.name).put("icon", it.icon)) } }).put("when", JSONObject().put("day", day).put("from", from).put("till", till))
/** Reads "rooms" and "when" as the server sends them. Null from a server that has neither. */
fun JSONObject.plan(): Plan? {
    val w = optJSONObject("when") ?: return null
    return Plan(optJSONArray("rooms")?.map { Room(getString("name"), optString("icon")) } ?: emptyList(), w.optString("day"), w.getInt("from"), w.getInt("till"))
}
fun JSONObject.mark() = Mark(getString("person"), getBoolean("present"), getLong("at"), optString("device"), optBoolean("manual"))
fun JSONArray.floats() = FloatArray(length()) { getDouble(it).toFloat() }
fun FloatArray.json() = JSONArray().also { a -> forEach { a.put(it.toDouble()) } }
inline fun <T> JSONArray.map(f: JSONObject.() -> T): List<T> = List(length()) { getJSONObject(it).f() }
