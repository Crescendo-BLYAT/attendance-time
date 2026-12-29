package com.crescendotime.attendancetime

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtLoggingLevel
import ai.onnxruntime.OrtSession
import android.graphics.Bitmap
import java.io.ByteArrayOutputStream
import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** One upright camera picture, 4 bytes a pixel (red, green, blue, unused). */
class Frame(val w: Int, val h: Int, val stride: Int, val rgba: ByteArray)

/** Points run from left to right as seen in the picture: eye, eye, nose, mouth corner, mouth corner. */
class Face(val score: Float, val x: Float, val y: Float, val w: Float, val h: Float, val pts: FloatArray) {
    /** Above 0 the nose points to the right side of the picture: the person turned to their own left. */
    val turn: Float
        get() {
            val ex = (pts[0] + pts[2]) / 2
            val d = sqrt((pts[2] - pts[0]) * (pts[2] - pts[0]) + (pts[3] - pts[1]) * (pts[3] - pts[1]))
            return if (d < 1f) 0f else (pts[4] - ex) / d
        }

    fun overlap(o: Face): Float {
        val ix = max(0f, min(x + w, o.x + o.w) - max(x, o.x))
        val iy = max(0f, min(y + h, o.y + o.h) - max(y, o.y))
        val i = ix * iy
        return i / (w * h + o.w * o.h - i)
    }
}

/** Finds and recognises faces on the phone. */
class Faces(private val load: (String) -> ByteArray) : AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private fun open(name: String): OrtSession = OrtSession.SessionOptions().use { o ->
        if (!Debug.on) o.setSessionLogLevel(OrtLoggingLevel.ORT_LOGGING_LEVEL_ERROR)
        o.setIntraOpNumThreads(min(4, max(1, Runtime.getRuntime().availableProcessors() / 2)))
        env.createSession(load(name), o)
    }

    private val detect by lazy { open("detect.onnx") }
    private val recognize by lazy { open("recognize.onnx") }
    private val genderNet by lazy { open("gender.onnx") }

    fun find(f: Frame, limit: Float = 0.7f): List<Face> {
        val k = min(1f, 1280f / max(f.w, f.h))
        val w = (f.w * k).toInt()
        val h = (f.h * k).toInt()
        val pw = ceil(w / 32f).toInt() * 32
        val ph = ceil(h / 32f).toInt() * 32
        val n = pw * ph
        val input = FloatArray(n * 3)
        for (y in 0 until h) {
            val sy = if (k == 1f) y else min(f.h - 1, (y / k).toInt())
            var o = y * pw
            for (x in 0 until w) {
                val p = sy * f.stride + (if (k == 1f) x else min(f.w - 1, (x / k).toInt())) * 4
                input[o] = (f.rgba[p + 2].toInt() and 255).toFloat()
                input[o + n] = (f.rgba[p + 1].toInt() and 255).toFloat()
                input[o + 2 * n] = (f.rgba[p].toInt() and 255).toFloat()
                o++
            }
        }
        val out = ArrayList<Face>()
        OnnxTensor.createTensor(env, FloatBuffer.wrap(input), longArrayOf(1, 3, ph.toLong(), pw.toLong())).use { t ->
            detect.run(mapOf("input" to t)).use { r ->
                fun get(name: String) = (r[name].get() as OnnxTensor).floatBuffer
                for (s in intArrayOf(8, 16, 32)) {
                    val cols = pw / s
                    val cls = get("cls_$s"); val obj = get("obj_$s"); val box = get("bbox_$s"); val kps = get("kps_$s")
                    for (i in 0 until cls.remaining()) {
                        val score = sqrt(cls[i].coerceIn(0f, 1f) * obj[i].coerceIn(0f, 1f))
                        if (score < limit) continue
                        val c = i % cols
                        val row = i / cols
                        val bw = exp(box[i * 4 + 2]) * s
                        val bh = exp(box[i * 4 + 3]) * s
                        val pts = FloatArray(10) { j -> (kps[i * 10 + j] + if (j % 2 == 0) c else row) * s / k }
                        out += Face(score, ((c + box[i * 4]) * s - bw / 2) / k, ((row + box[i * 4 + 1]) * s - bh / 2) / k, bw / k, bh / k, pts)
                    }
                }
            }
        }
        out.sortByDescending { it.score }
        val keep = ArrayList<Face>()
        for (a in out) if (keep.none { it.overlap(a) > 0.3f }) keep += a
        return keep
    }

    /** 128 numbers that describe the face, scaled to length 1. */
    fun describe(f: Frame, face: Face): FloatArray {
        // Turn, scale and shift the face so its five points land where the model expects them.
        var mx = 0f; var my = 0f; var rx = 0f; var ry = 0f
        for (i in 0 until 5) { mx += face.pts[2 * i] / 5; my += face.pts[2 * i + 1] / 5; rx += REF[2 * i] / 5; ry += REF[2 * i + 1] / 5 }
        var n = 0f; var a = 0f; var b = 0f
        for (i in 0 until 5) {
            val px = face.pts[2 * i] - mx; val py = face.pts[2 * i + 1] - my
            val qx = REF[2 * i] - rx; val qy = REF[2 * i + 1] - ry
            n += px * px + py * py; a += px * qx + py * qy; b += px * qy - py * qx
        }
        a /= n; b /= n
        val v = run(recognize, "data", warp(f, 112, a, b, rx - a * mx + b * my, ry - b * mx - a * my, false), 112)
        return unit(v)
    }

    /** Chance that the face is male, 0 to 1. Only a suggestion for the form. */
    fun male(f: Frame, face: Face): Float {
        val s = 224f / (max(face.w, face.h) * 1.2f)
        val cx = face.x + face.w / 2
        val cy = face.y + face.h / 2
        return run(genderNet, "input", warp(f, 224, s, 0f, 112 - cx * s, 112 - cy * s, true), 224)[0]
    }

    /** A small square picture of the head and shoulders, as JPEG. */
    fun photo(f: Frame, face: Face): ByteArray {
        val side = min(min(f.w, f.h).toFloat(), max(face.w, face.h) * 1.9f)
        val left = (face.x + face.w / 2 - side / 2).coerceIn(0f, f.w - side)
        val top = (face.y + face.h * 0.52f - side / 2).coerceIn(0f, f.h - side)
        val n = min(480, side.toInt())
        val a = n / side
        val v = warp(f, n, a, 0f, -left * a, -top * a, false)
        val px = IntArray(n * n) { i -> (255 shl 24) or (v[i].toInt() shl 16) or (v[n * n + i].toInt() shl 8) or v[2 * n * n + i].toInt() }
        return ByteArrayOutputStream().also { Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 86, it) }.toByteArray()
    }

    private fun run(s: OrtSession, name: String, data: FloatArray, size: Int): FloatArray =
        OnnxTensor.createTensor(env, FloatBuffer.wrap(data), longArrayOf(1, 3, size.toLong(), size.toLong())).use { t ->
            s.run(mapOf(name to t)).use { r -> (r[0] as OnnxTensor).floatBuffer.let { b -> FloatArray(b.remaining()) { i -> b[i] } } }
        }

    /** out = [a -b; b a] * in + (tx, ty), sampled between pixels. */
    private fun warp(f: Frame, size: Int, a: Float, b: Float, tx: Float, ty: Float, scaled: Boolean): FloatArray {
        val d = a * a + b * b
        val out = FloatArray(size * size * 3)
        val n = size * size
        for (y in 0 until size) for (x in 0 until size) {
            val ux = x - tx; val uy = y - ty
            val sx = (a * ux + b * uy) / d
            val sy = (a * uy - b * ux) / d
            val x0 = kotlin.math.floor(sx).toInt(); val y0 = kotlin.math.floor(sy).toInt()
            val fx = sx - x0; val fy = sy - y0
            for (c in 0 until 3) {
                val v = px(f, x0, y0, c) * (1 - fx) * (1 - fy) + px(f, x0 + 1, y0, c) * fx * (1 - fy) + px(f, x0, y0 + 1, c) * (1 - fx) * fy + px(f, x0 + 1, y0 + 1, c) * fx * fy
                out[c * n + y * size + x] = if (scaled) (v / 255f - MEAN[c]) / STD[c] else v
            }
        }
        return out
    }

    private fun px(f: Frame, x: Int, y: Int, c: Int): Float = if (x < 0 || y < 0 || x >= f.w || y >= f.h) 0f else (f.rgba[y * f.stride + x * 4 + c].toInt() and 255).toFloat()

    /** Loads the models ahead of the first picture. */
    fun warmUp() { detect; recognize }

    override fun close() {}

    companion object {
        private val REF = floatArrayOf(38.2946f, 51.6963f, 73.5318f, 51.5014f, 56.0252f, 71.7366f, 41.5493f, 92.3655f, 70.7299f, 92.2041f)
        private val MEAN = floatArrayOf(0.485f, 0.456f, 0.406f)
        private val STD = floatArrayOf(0.229f, 0.224f, 0.225f)

        fun unit(v: FloatArray): FloatArray {
            var n = 0f
            for (x in v) n += x * x
            n = sqrt(n)
            return if (n < 1e-6f) v else FloatArray(v.size) { v[it] / n }
        }

        fun same(a: FloatArray, b: FloatArray): Float { var d = 0f; for (i in a.indices) d += a[i] * b[i]; return d }
    }
}

/** Compares a face with everyone registered. */
class Matcher(people: List<Person>) {
    private val list = people.filter { it.faces.isNotEmpty() }

    sealed interface Result
    data class Known(val person: Person) : Result
    data object Unknown : Result
    data object Unsure : Result

    fun match(v: FloatArray): Result {
        val scores = list.map { p -> p to p.faces.maxOf { Faces.same(it, v) } }
        val best = scores.maxOfOrNull { it.second } ?: -1f
        if (best < STRANGER) return Unknown
        if (best < SURE) return Unsure
        // Close calls. An Unknown entry beside one named person is that person listed twice; two named people are never guessed between.
        val close = scores.filter { best - it.second < GAP }
        val named = close.filter { !it.first.unknown }
        val pick = when {
            close.size == 1 -> close[0]
            named.size == 1 -> named[0]
            named.isEmpty() -> close.filter { it.second >= SURE }.minWith(compareBy({ it.first.name.length }, { it.first.name }))
            else -> return Unsure
        }
        return if (pick.second >= SURE) Known(pick.first) else Unsure
    }

    companion object {
        // Measured on public photos: these keep wrong names near zero.
        const val SURE = 0.48f
        const val GAP = 0.06f
        const val STRANGER = 0.38f
    }
}

/** Someone the camera keeps seeing who is not registered: enough to add them and name them later. */
class Newcomer(val faces: List<FloatArray>, val photo: ByteArray, val gender: String)

/** A face the camera could not settle on. Someone looks at it on the PC. */
class Unclear(val faces: List<FloatArray>, val photo: ByteArray, val gender: String)

/** Follows each face from picture to picture, so a name needs two agreeing looks and nobody is checked over and over. */
class Tracker(private val faces: Faces) {
    class Track(var face: Face) {
        var person: Person? = null
        internal var lead: String? = null
        internal var agree = 0
        internal var missed = 0
        internal var nextLook = 0L
        internal var lastLook = 0L
        internal val looks = ArrayList<FloatArray>()
        internal var best = 0f
        internal var photo: ByteArray? = null
        internal var gender = ""
        internal var seen = 0
        // The best looks while it stays unnamed, kept for the review on the PC.
        internal var doubts = 0
        internal var doubtSince = 0L
        internal val doubtLooks = ArrayList<FloatArray>()
        internal var doubtBest = 0f
        internal var clear = false
        internal var doubtPhoto: ByteArray? = null
        internal var doubtGender = ""
        internal var reported = false
        /** In view for a while and still without a name. */
        val unclear get() = person == null && missed == 0 && seen >= 12
    }

    class Seen(val known: List<Person>, val fresh: List<Pair<Track, Newcomer>>, val unclear: List<Unclear> = emptyList())

    /** Someone who left the picture before they were settled. Held for a moment, in case the next picture settles them. */
    private class Passer(val lead: String?, val at: Long, var clue: Unclear)
    private val passers = ArrayList<Passer>()
    /** Faces settled a moment ago, so a last glimpse of them is not taken for someone else. */
    private val recent = ArrayList<Pair<Long, List<FloatArray>>>()

    private var looks = 0L
    @Volatile var tracks: List<Track> = emptyList()
        private set

    /** Returns the people confirmed, and the strangers settled on, for the first time in this picture. */
    @Synchronized fun update(f: Frame, found: List<Face>, matcher: Matcher, now: Long): Seen {
        val free = tracks.toMutableList()
        val next = ArrayList<Track>()
        for (face in found) {
            val t = free.maxByOrNull { it.face.overlap(face) }?.takeIf { it.face.overlap(face) > 0.25f }
            if (t != null) { free.remove(t); t.face = face; t.missed = 0; next += t } else next += Track(face)
        }
        val left = ArrayList<Unclear>()
        for (t in next) t.seen++
        for (t in free) if (++t.missed <= 3) next += t else report(t)?.let { left += it } ?: passed(t, now)
        recent.removeAll { now - it.first > HOLD }
        tracks = next

        val known = ArrayList<Person>()
        val fresh = ArrayList<Pair<Track, Newcomer>>()
        // Unnamed faces first, taking turns, a few per picture, so the preview stays smooth in a full room.
        next.filter { it.missed == 0 && now >= it.nextLook && it.face.w >= MIN_FACE }.sortedWith(compareBy({ it.person != null }, { it.lastLook }, { -it.face.w })).take(LOOKS).forEach { t ->
            t.lastLook = ++looks
            val v = faces.describe(f, t.face)
            when (val r = matcher.match(v)) {
                is Matcher.Known -> {
                    forget(t)
                    if (t.lead == r.person.id) t.agree++ else { t.lead = r.person.id; t.agree = 1; if (t.person?.id != r.person.id) t.person = null }
                    // Someone walking fast can jump too far between two pictures to be followed. Both looks still count.
                    if (t.agree == 1 && t.person == null && glimpsed(r.person.id, now)) t.agree = 2
                    if (t.agree >= 2 && t.person == null) { t.person = r.person; known += r.person; settled(t); done(r.person.faces + listOf(v), r.person.id, now) }
                    else if (t.person == null) doubt(f, t, v, now, false)
                }
                Matcher.Unknown -> {
                    t.agree = 0; t.lead = null
                    if (t.person == null) { val n = newcomer(f, t, v); if (n != null) { fresh += t to n; settled(t); t.reported = true; done(n.faces, null, now) } else doubt(f, t, v, now) }
                }
                Matcher.Unsure -> if (t.person == null) doubt(f, t, v, now)
            }
            t.nextLook = now + if (t.person != null) 2500 else 0
        }
        for (t in next) if (t.doubts > 0 && now - t.doubtSince > LONG) report(t)?.let { left += it }
        passers.removeAll { p -> (now - p.at > HOLD).also { if (it) left += p.clue } }
        return Seen(known, fresh, left)
    }

    /** What is still unsettled when counting ends. */
    @Synchronized fun rest(): List<Unclear> {
        val left = tracks.mapNotNull { t -> report(t).also { if (it == null) passed(t, 0) } }
        return left + passers.map { it.clue }.also { passers.clear() }
    }

    /** One look at this person moments ago, by a face that is not in the picture any more. */
    private fun glimpsed(id: String, now: Long) = passers.any { it.lead == id && now - it.at <= HOLD } || tracks.any { it.missed > 0 && it.person == null && it.lead == id }

    private fun like(a: List<FloatArray>, b: List<FloatArray>) = a.any { x -> b.any { Faces.same(x, it) >= SAME } }

    /** Drops earlier glimpses of someone who is settled now. */
    private fun done(faces: List<FloatArray>, id: String?, now: Long) {
        recent += now to faces
        passers.removeAll { it.lead != null && it.lead == id || like(it.clue.faces, faces) }
        for (t in tracks) if (t.missed > 0 && t.person == null && (t.lead != null && t.lead == id || like(t.doubtLooks, faces))) { settled(t); t.reported = true }
    }

    /** Left too soon for a name, but seen clearly at least once: a person can still say who it was. */
    private fun passed(t: Track, now: Long) {
        if (t.person != null || t.reported || !t.clear || recent.any { like(it.second, t.doubtLooks) }) return
        t.reported = true
        val clue = Unclear(t.doubtLooks.toList(), t.doubtPhoto!!, t.doubtGender)
        val same = passers.find { like(it.clue.faces, clue.faces) }
        // Later looks at someone coming closer are the better ones.
        if (same == null) passers += Passer(t.lead, now, clue) else same.clue = Unclear((clue.faces + same.clue.faces).take(6), clue.photo, clue.gender.ifEmpty { same.clue.gender })
    }

    private fun doubt(f: Frame, t: Track, v: FloatArray, now: Long, stranger: Boolean = true) {
        if (t.reported) return
        if (t.doubts++ == 0) t.doubtSince = now
        val quality = t.face.w * t.face.score * (1 - 0.5f * min(1f, abs(t.face.turn)))
        if (quality > t.doubtBest * 1.1f) {
            t.doubtBest = quality; t.doubtPhoto = faces.photo(f, t.face); t.clear = t.clear || t.face.w >= PASS_FACE && t.face.score >= 0.8f
            if (stranger) t.doubtGender = if (faces.male(f, t.face) >= 0.5f) "male" else "female"
            t.doubtLooks.add(0, v); if (t.doubtLooks.size > 3) t.doubtLooks.removeAt(3)
        }
    }

    private fun settled(t: Track) { t.doubts = 0; t.doubtLooks.clear(); t.doubtBest = 0f; t.doubtPhoto = null; t.clear = false }

    /** Each unsettled face once, and only if it was looked at often enough to be more than a flicker. */
    private fun report(t: Track): Unclear? {
        if (t.person != null || t.reported || t.doubts < DOUBTS) return null
        t.reported = true
        return Unclear(t.doubtLooks.toList(), t.doubtPhoto!!, t.doubtGender).also { settled(t) }
    }

    private fun forget(t: Track) { t.looks.clear(); t.best = 0f; t.photo = null }

    /** Only clear, front-facing looks that agree with each other count, so blurs and passers-by do not become people. */
    private fun newcomer(f: Frame, t: Track, v: FloatArray): Newcomer? {
        val face = t.face
        if (face.w < CLEAR_FACE || face.score < 0.8f || abs(face.turn) > 0.3f) return null
        if (t.looks.isNotEmpty() && t.looks.any { Faces.same(it, v) < STEADY }) forget(t)
        t.looks += v
        val quality = face.w * face.score * (1 - abs(face.turn))
        if (quality > t.best) { t.best = quality; t.photo = faces.photo(f, face); t.gender = if (faces.male(f, face) >= 0.5f) "male" else "female" }
        if (t.looks.size < 4) return null
        return Newcomer(t.looks.toList(), t.photo!!, t.gender).also { forget(t) }
    }

    companion object {
        const val MIN_FACE = 36f
        const val CLEAR_FACE = 72f
        const val LOOKS = 4
        const val DOUBTS = 8
        const val LONG = 40_000L
        /** A face this wide, about 3 m away, is clear enough for someone to recognise on the PC. */
        const val PASS_FACE = 48f
        const val HOLD = 5_000L
        /** Two looks are the same person above this, as on the PC. */
        const val SAME = 0.42f
        /** Looks at one face in fair light agree above 0.8. In near darkness they drift apart, and a registered person can pass for a stranger. */
        const val STEADY = 0.75f
    }
}
