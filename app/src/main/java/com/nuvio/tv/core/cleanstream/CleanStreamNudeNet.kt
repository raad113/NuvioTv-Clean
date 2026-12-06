package com.nuvio.tv.core.cleanstream

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.nuvio.tv.BuildConfig
import java.nio.FloatBuffer

/**
 * NuvioTv-Clean: NudeNet 320n (assets/nudenet/320n.onnx, AGPL-3.0, licence beside it)
 * run with ONNX Runtime, for the editors' AI scene hints. It finds exposed and covered
 * body parts and faces in one frame. Preprocessing and decoding follow NudeNet 3.4.2's
 * own nudenet.py: the frame is padded at the right/bottom to a square, scaled to
 * 320 x 320, RGB, /255, NCHW; the output [1, 22, 2100] holds per anchor 4 box values
 * (centre x, centre y, w, h in model pixels) and 18 class scores.
 */
object CleanStreamNudeNet {
    private const val TAG = "CleanStreamNudeNet"
    private const val SIZE = 320
    private const val MIN_SCORE = 0.25f
    private const val NMS_IOU = 0.45f

    /** NudeNet's label order (nudenet.py). */
    private val LABELS = listOf(
        "FEMALE_GENITALIA_COVERED", "FACE_FEMALE", "BUTTOCKS_EXPOSED", "FEMALE_BREAST_EXPOSED",
        "FEMALE_GENITALIA_EXPOSED", "MALE_BREAST_EXPOSED", "ANUS_EXPOSED", "FEET_EXPOSED",
        "BELLY_COVERED", "FEET_COVERED", "ARMPITS_COVERED", "ARMPITS_EXPOSED", "FACE_MALE",
        "BELLY_EXPOSED", "MALE_GENITALIA_EXPOSED", "ANUS_COVERED", "FEMALE_BREAST_COVERED",
        "BUTTOCKS_COVERED",
    )

    @Volatile private var session: OrtSession? = null
    @Volatile private var failed = false

    /** True when the model itself can't be loaded on this device (not just one frame). */
    val loadFailed: Boolean get() = failed

    /** NuvioTv-Clean: why the check last failed, for the sync report ("AI hints:"). */
    @Volatile var lastError: String? = null
        private set

    /** Frames in a row that failed; the check stops for the film after 5. */
    @Volatile var frameFailuresInRow = 0
        private set

    /*
     * Safety step (build 187 closed the app at the first check): until the check has worked
     * 3 times on this app version, a flag is written before each model load or run and
     * cleared after it. Finding it still set means the app closed during the check, so the
     * setting is turned off and a report is sent instead of crashing again.
     */
    private const val GUARD_PREFS = "cleanstream_ai_guard"
    private const val KEY_RUNNING = "running"
    private const val KEY_RUNNING_AT = "running_at"
    private const val KEY_RUNNING_VERSION = "running_version"
    private const val KEY_OK = "ok_runs_"
    private const val OK_RUNS = 3

    private fun guardPrefs(context: Context) =
        context.applicationContext.getSharedPreferences(GUARD_PREFS, Context.MODE_PRIVATE)

    private fun guarded(context: Context): Boolean =
        guardPrefs(context).getInt(KEY_OK + BuildConfig.VERSION_CODE, 0) < OK_RUNS

    private fun <T> guard(context: Context, block: () -> T): T {
        if (!guarded(context)) return block()
        val prefs = guardPrefs(context)
        // When and on which version, so a closing for another reason or an older build's
        // leftover flag isn't taken for a crash
        prefs.edit().putLong(KEY_RUNNING_AT, System.currentTimeMillis())
            .putInt(KEY_RUNNING_VERSION, BuildConfig.VERSION_CODE).putBoolean(KEY_RUNNING, true).commit()
        // A Java error clears it too; only a real crash leaves it set
        try {
            return block()
        } finally {
            prefs.edit().putBoolean(KEY_RUNNING, false).commit()
        }
    }

    private fun countGoodRun(context: Context) {
        if (!guarded(context)) return
        val prefs = guardPrefs(context)
        val key = KEY_OK + BuildConfig.VERSION_CODE
        prefs.edit().putInt(key, prefs.getInt(key, 0) + 1).apply()
    }

    /** True (once) when the app closed during the last check: the setting is turned off. */
    private fun closedDuringLastCheck(context: Context): Boolean {
        val prefs = guardPrefs(context)
        if (!prefs.getBoolean(KEY_RUNNING, false)) return false
        prefs.edit().putBoolean(KEY_RUNNING, false).commit()
        if (prefs.getInt(KEY_RUNNING_VERSION, -1) != BuildConfig.VERSION_CODE) return false
        if (!crashedSince(context, prefs.getLong(KEY_RUNNING_AT, 0L))) return false
        runCatching { CleanStreamSettings.setAiHintsEnabled(false) }
        CrashRecorder.recordHandled(
            "AI scene check",
            IllegalStateException("The app closed during the picture check; the AI setting was turned off"),
        )
        return true
    }

    /**
     * Whether Android recorded a crash or freeze since [since] (Android 11+). Swiping the app
     * away, a force-stop or a low-memory closing is not a crash. Older Android can't tell, so
     * there any closing during a check counts.
     */
    private fun crashedSince(context: Context, since: Long): Boolean {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.R) return true
        return runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
            am.getHistoricalProcessExitReasons(context.packageName, 0, 5).any { exit ->
                exit.timestamp >= since && exit.reason in setOf(
                    android.app.ApplicationExitInfo.REASON_CRASH_NATIVE,
                    android.app.ApplicationExitInfo.REASON_CRASH,
                    android.app.ApplicationExitInfo.REASON_ANR,
                )
            }
        }.getOrDefault(true)
    }

    /** A new film starts: failed frames from the last one don't count against it. */
    /**
     * Two threads, started from the checks' low-priority thread (threads inherit its priority):
     * by default ONNX Runtime used every core at once, which the owner felt as a lagging film
     * (build 218, 4K Dolby Vision); with one thread a check took about 4 s (build 220), too slow
     * for short scenes.
     */
    private fun quietOptions() = OrtSession.SessionOptions().apply {
        setIntraOpNumThreads(2)
        setInterOpNumThreads(1)
    }

    fun startNewTitle() {
        frameFailuresInRow = 0
    }

    private fun session(context: Context): OrtSession? {
        if (failed) return null
        session?.let { return it }
        return synchronized(this) {
            if (session == null && closedDuringLastCheck(context)) {
                failed = true
                lastError = "the app closed during the last picture check; setting turned off"
                return@synchronized null
            }
            session ?: runCatching {
                val bytes = context.applicationContext.assets.open("nudenet/320n.onnx").use { it.readBytes() }
                guard(context) { OrtEnvironment.getEnvironment().createSession(bytes, quietOptions()) }
            }.onFailure {
                failed = true
                lastError = "model load: ${it.javaClass.simpleName}: ${it.message?.take(200)}"
                Log.w(TAG, "NudeNet could not be loaded: ${it.message}")
                CrashRecorder.recordHandled("AI scene check (model load)", it)
            }.getOrNull().also { session = it }
        }
    }

    /** What NudeNet sees in [bitmap], boxes as fractions of the frame; null when it can't run. */
    fun detect(context: Context, bitmap: Bitmap): List<AiBox>? {
        val session = session(context) ?: return null
        return runCatching {
            runModel(context, session, SIZE, bitmap)
        }.onFailure {
            frameFailuresInRow++
            lastError = "frame: ${it.javaClass.simpleName}: ${it.message?.take(200)}"
            Log.w(TAG, "NudeNet failed on a frame: ${it.message}")
            CrashRecorder.recordHandled("AI scene check (frame)", it)
        }.onSuccess { frameFailuresInRow = 0; countGoodRun(context) }.getOrNull()
    }

    /**
     * NuvioTv-Clean: a wide frame (a 2.39:1 film) is checked in square parts (left, right and,
     * when very wide, the middle), each at the model's full size, then the boxes are put back
     * on the whole frame and boxes found twice where parts overlap are merged. Padding the
     * whole wide frame to one square made people too small to be seen.
     */
    fun detectTiled(context: Context, bitmap: Bitmap): List<AiBox>? {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= h * 1.2f) return detect(context, bitmap)
        val lefts = buildList {
            add(0)
            if (w > h * 2) add((w - h) / 2)
            add(w - h)
        }.distinct()
        val all = ArrayList<AiBox>()
        for (left in lefts) {
            val part = Bitmap.createBitmap(bitmap, left, 0, h, h)
            val boxes = try { detect(context, part) } finally { if (part !== bitmap) part.recycle() }
            boxes ?: return null
            boxes.mapTo(all) { b ->
                b.copy(x = (left + b.x * h) / w, w = b.w * h / w)
            }
        }
        // Merge boxes found in two parts (same label, overlapping)
        val kept = ArrayList<AiBox>()
        for (b in all.sortedByDescending { it.score }) {
            if (kept.none { it.label == b.label && boxIou(it, b) > NMS_IOU }) kept += b
        }
        return kept
    }

    private fun boxIou(a: AiBox, b: AiBox): Float {
        val x1 = maxOf(a.x, b.x)
        val y1 = maxOf(a.y, b.y)
        val x2 = minOf(a.x + a.w, b.x + b.w)
        val y2 = minOf(a.y + a.h, b.y + b.h)
        val inter = maxOf(0f, x2 - x1) * maxOf(0f, y2 - y1)
        val union = a.w * a.h + b.w * b.h - inter
        return if (union <= 0f) 0f else inter / union
    }

    /** Runs one model ([size] x [size] input) on [bitmap]; boxes as fractions of the bitmap. */
    private fun runModel(context: Context, session: OrtSession, size: Int, bitmap: Bitmap): List<AiBox> {
        val w = bitmap.width
        val h = bitmap.height
        val side = maxOf(w, h)
        // Pad right/bottom to a square, then scale to the model's size (as nudenet.py)
        val square = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        android.graphics.Canvas(square).apply {
            drawColor(android.graphics.Color.BLACK)
            drawBitmap(bitmap, 0f, 0f, null)
        }
        val scaled = Bitmap.createScaledBitmap(square, size, size, true)
        if (scaled !== square) square.recycle()
        val pixels = IntArray(size * size)
        scaled.getPixels(pixels, 0, size, 0, 0, size, size)
        scaled.recycle()
        val plane = size * size
        val input = FloatBuffer.allocate(3 * plane)
        for (i in 0 until plane) {
            val p = pixels[i]
            input.put(i, ((p shr 16) and 0xFF) / 255f)
            input.put(plane + i, ((p shr 8) and 0xFF) / 255f)
            input.put(2 * plane + i, (p and 0xFF) / 255f)
        }
        val env = OrtEnvironment.getEnvironment()
        val inputName = session.inputNames.first()
        return OnnxTensor.createTensor(env, input, longArrayOf(1, 3, size.toLong(), size.toLong())).use { tensor ->
            guard(context) { session.run(mapOf(inputName to tensor)) }.use { result ->
                @Suppress("UNCHECKED_CAST")
                val out = (result[0].value as Array<Array<FloatArray>>)[0] // [22][anchors]
                decode(out, side, w, h, size)
            }
        }
    }

    /* -------------------------------------------------------------------------------- */
    /* The big model (NudeNet 640m, about 100 MB): the owner's choice, December 2026.      */
    /* Downloaded once on an editor's TV when the AI setting is on (not in the APK), and   */
    /* used only for a second look at moments the small model found suspicious.           */
    /* -------------------------------------------------------------------------------- */

    private const val BIG_SIZE = 640
    /** Our own copy first (Mirror AI model workflow), then NudeNet's release. */
    private val BIG_URLS = listOf(
        "https://github.com/raad113/nuviotv-clean/releases/download/ai-model-nudenet-640m/640m.onnx",
        "https://github.com/notAI-tech/NudeNet/releases/download/v3.4-weights/640m.onnx",
    )
    private const val BIG_MIN_BYTES = 50_000_000L
    private const val BIG_RETRY_MS = 10 * 60_000L

    @Volatile private var bigSession: OrtSession? = null
    @Volatile private var bigFailed = false
    @Volatile private var bigDownloading = false
    @Volatile private var bigRetryAt = 0L
    @Volatile private var bigOnDisk = false

    /** For the sync report: "ready", "downloading 40%", "download failed: ...", ... */
    /**
     * The big model's second look is switched off (the owner's choice, December 2026): on a
     * Google TV Streamer one look took 16-24 s, kept the processor busy and found nothing in
     * Troy. The code stays; set this to true to bring it back.
     */
    const val BIG_MODEL_ENABLED = false

    @Volatile var bigState: String = if (BIG_MODEL_ENABLED) "not downloaded yet" else "off"
        private set

    private fun bigFile(context: Context) = java.io.File(context.applicationContext.filesDir, "nudenet/640m.onnx")

    /** True when the big model's file is on the TV and it hasn't failed. */
    fun bigAvailable(context: Context): Boolean =
        BIG_MODEL_ENABLED && !bigFailed && (bigSession != null || bigFile(context).length() >= BIG_MIN_BYTES)

    /** Starts the one-time download in the background when needed; safe to call often. */
    fun ensureBigModel(context: Context) {
        if (!BIG_MODEL_ENABLED) return
        if (bigOnDisk || bigFailed || bigSession != null || bigDownloading) return
        val file = bigFile(context)
        if (file.length() >= BIG_MIN_BYTES) { bigOnDisk = true; if (bigState.startsWith("not")) bigState = "on the TV"; return }
        if (System.currentTimeMillis() < bigRetryAt) return
        bigDownloading = true
        bigState = "downloading"
        Thread({
            val part = java.io.File(file.parentFile, "640m.onnx.part")
            val errors = mutableListOf<String>()
            for (url in BIG_URLS) {
            try {
                file.parentFile?.mkdirs()
                val conn = (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {
                    connectTimeout = 20_000
                    readTimeout = 60_000
                    instanceFollowRedirects = true
                }
                try {
                    if (conn.responseCode !in 200..299) error("HTTP ${conn.responseCode}")
                    // A web page instead of the file (a sign-in or block page, a VPN's page)
                    val type = conn.contentType.orEmpty()
                    if (type.startsWith("text/")) error("got a web page ($type) from ${conn.url.host}")
                    val total = conn.contentLengthLong
                    var done = 0L
                    conn.inputStream.use { input ->
                        part.outputStream().use { out ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                done += n
                                if (total > 0) bigState = "downloading ${done * 100 / total}%"
                            }
                        }
                    }
                    if (part.length() < BIG_MIN_BYTES || (total > 0 && part.length() != total)) error("incomplete (${part.length()} bytes)")
                    if (!part.renameTo(file)) error("could not save")
                    bigOnDisk = true
                    bigState = "on the TV"
                } finally {
                    conn.disconnect()
                }
                break
            } catch (t: Throwable) {
                part.delete()
                errors += "${java.net.URL(url).host}: ${t.message?.take(100)}"
            }
            }
            if (!bigOnDisk) {
                bigRetryAt = System.currentTimeMillis() + BIG_RETRY_MS
                bigState = "download failed: ${errors.joinToString(" / ")}"
                Log.w(TAG, "Big NudeNet model download failed: $errors")
            }
            bigDownloading = false
        }, "nudenet-640m-download").start()
    }

    private fun bigSession(context: Context): OrtSession? {
        if (bigFailed) return null
        bigSession?.let { return it }
        return synchronized(this) {
            bigSession ?: runCatching {
                val file = bigFile(context)
                if (file.length() < BIG_MIN_BYTES) return@synchronized null
                // Loaded from the file (not into memory first): it is about 100 MB
                guard(context) { OrtEnvironment.getEnvironment().createSession(file.absolutePath, quietOptions()) }
            }.onFailure {
                bigFailed = true
                // A damaged file: delete it so the next app start downloads it again
                runCatching { bigFile(context).delete() }
                bigOnDisk = false
                bigState = "load failed: ${it.javaClass.simpleName}: ${it.message?.take(120)}"
                CrashRecorder.recordHandled("AI scene check (big model load)", it)
            }.getOrNull()?.also { bigSession = it; bigState = "ready" }
        }
    }

    /** The big model's look at [bitmap] (boxes as fractions of it); null when it can't run. */
    fun detectBig(context: Context, bitmap: Bitmap): List<AiBox>? {
        val session = bigSession(context) ?: return null
        return runCatching { runModel(context, session, BIG_SIZE, bitmap) }
            .onFailure {
                bigFailed = true
                bigState = "failed: ${it.javaClass.simpleName}: ${it.message?.take(120)}"
                CrashRecorder.recordHandled("AI scene check (big model)", it)
            }.getOrNull()
    }

    private class Raw(val label: Int, val score: Float, val x: Float, val y: Float, val w: Float, val h: Float)

    private fun decode(out: Array<FloatArray>, side: Int, frameW: Int, frameH: Int, size: Int): List<AiBox> {
        val anchors = out[0].size
        val raws = ArrayList<Raw>()
        for (a in 0 until anchors) {
            var best = -1
            var bestScore = 0f
            for (c in LABELS.indices) {
                val s = out[4 + c][a]
                if (s > bestScore) { bestScore = s; best = c }
            }
            if (best < 0 || bestScore < MIN_SCORE) continue
            // Model pixels -> padded-square pixels -> frame fractions
            val scale = side.toFloat() / size
            val bw = out[2][a] * scale
            val bh = out[3][a] * scale
            val bx = (out[0][a] * scale - bw / 2).coerceIn(0f, frameW.toFloat())
            val by = (out[1][a] * scale - bh / 2).coerceIn(0f, frameH.toFloat())
            raws += Raw(best, bestScore, bx, by, minOf(bw, frameW - bx), minOf(bh, frameH - by))
        }
        // Non-maximum suppression, per label
        val kept = ArrayList<Raw>()
        for (r in raws.sortedByDescending { it.score }) {
            if (kept.none { it.label == r.label && iou(it, r) > NMS_IOU }) kept += r
        }
        return kept.map {
            AiBox(LABELS[it.label], it.score, it.x / frameW, it.y / frameH, it.w / frameW, it.h / frameH)
        }
    }

    private fun iou(a: Raw, b: Raw): Float {
        val x1 = maxOf(a.x, b.x)
        val y1 = maxOf(a.y, b.y)
        val x2 = minOf(a.x + a.w, b.x + b.w)
        val y2 = minOf(a.y + a.h, b.y + b.h)
        val inter = maxOf(0f, x2 - x1) * maxOf(0f, y2 - y1)
        val union = a.w * a.h + b.w * b.h - inter
        return if (union <= 0f) 0f else inter / union
    }
}
