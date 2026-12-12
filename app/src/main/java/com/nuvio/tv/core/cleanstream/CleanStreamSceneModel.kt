package com.nuvio.tv.core.cleanstream

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.nuvio.tv.BuildConfig
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.FloatBuffer
import java.security.MessageDigest

/**
 * NuvioTv-Clean: the scene model for AI scenes found ahead of playback (CleanStreamSceneRules).
 *
 * TinyCLIP ViT-40M/32 (MIT licence, Microsoft) turns a picture into an embedding of 512
 * numbers; the "head" (scene_head.json) turns that into scores for safe, kissing, nudity
 * and sex. The files (about 39 MB) are not in the APK: they are downloaded once from the
 * skip server (genuine app only, CleanStreamDeviceProof; the public GitHub copy was removed
 * in December 2026), checked against their SHA-256 and kept on the device. They are made with
 * tools/make_scene_model.py. TinyCLIP's licence is in assets/scenes/TINYCLIP_LICENSE.txt.
 *
 * Input: RGB, 224 x 224, CLIP-normalised, NCHW. A wide picture (wider than 1.9:1) is
 * scored in three square parts (left, middle, right) and each kind keeps its best score,
 * so people at the sides of a 2.39:1 film are seen too.
 */
object CleanStreamSceneModel {
    private const val TAG = "CleanStreamSceneModel"
    private const val SIZE = 224
    private val MEAN = floatArrayOf(0.48145466f, 0.4578275f, 0.40821073f)
    private val STD = floatArrayOf(0.26862954f, 0.26130258f, 0.27577711f)

    private const val ENCODER = "scene_encoder.onnx"
    private const val HEAD = "scene_head.json"
    private val SHA256 = mapOf(
        ENCODER to "a491b82849217173ef6e730448f72a79b8d5d84592e06653d739df69393b3cf9",
        HEAD to "7691fbae32dc7db5bb2bfa26acc21fd01fce5dcac8dbb7bf58c75c544db35438",
    )
    /** Exact sizes: a different size (a sign-in or error page) is reported, not saved. */
    private val SIZES = mapOf(ENCODER to 40_202_217L, HEAD to 130_179L)

    @Volatile private var session: OrtSession? = null
    @Volatile private var head: AiSceneHead? = null

    /**
     * A head trained on the skip server from editors' examples (CleanStreamSceneTeaching),
     * saved next to the model. Used instead of the prompt head while it is there; the
     * server says when the TVs should go back ("version 0").
     */
    private const val TRAINED_HEAD = "scene_head_trained.json"
    /** The first head, made by tools/make_scene_model.py (PROMPTS), kept in the app's assets. */
    private const val BUILT_IN_HEAD = "scenes/scene_head_4.json"
    private const val HEAD_PREFS = "cleanstream_scene_head"
    private const val KEY_VERSION = "version"
    private const val KEY_CHECKED_AT = "checked_at"
    private const val HEAD_CHECK_EVERY_MS = 6 * 60 * 60 * 1000L

    /** The head in use, for the sync report: 0 = the first (prompt) head. */
    @Volatile var headVersion: Int = 0
        private set
    @Volatile private var failed = false

    /** Why the model last failed (download, load or a picture), for the sync report. */
    @Volatile var lastError: String? = null
        private set

    val loadFailed: Boolean get() = failed

    private fun dir(context: Context) = File(context.applicationContext.filesDir, "scenes")

    /** True when both files are on the device and match their SHA-256. */
    fun isDownloaded(context: Context): Boolean =
        SHA256.all { (name, sha) -> File(dir(context), name).let { it.isFile && sha256(it) == sha } }

    /**
     * Downloads the files when they are missing (once; about 39 MB). Runs on a background
     * thread. Returns false when they could not be fetched or did not match.
     */
    fun ensureDownloaded(context: Context): Boolean {
        val d = dir(context).apply { mkdirs() }
        val server = CleanStreamSettings.current.serverUrl.trimEnd('/')
        for ((name, sha) in SHA256) {
            val target = File(d, name)
            if (target.isFile && sha256(target) == sha) continue
            // The skip server gives the files only to the genuine app (CleanStreamDeviceProof)
            if (CleanStreamDeviceProof.token.isEmpty()) CleanStreamDeviceProof.ensureRegistered(context, server)
            var result = download(d, name, sha, "$server/api/scene-model/$name", fromServer = true)
            if (result == 403 && renewedDuringDownload) {
                // The server didn't accept the pass and a new one was asked for: wait for it, try once more
                renewedDuringDownload = false
                CleanStreamDeviceProof.ensureRegistered(context, server)
                if (CleanStreamDeviceProof.token.isNotEmpty()) {
                    result = download(d, name, sha, "$server/api/scene-model/$name", fromServer = true)
                }
            }
            if (result != 0) {
                if (result == 403) lastError = "download $name: this TV can't prove it runs the genuine app"
                return false
            }
        }
        return true
    }

    /** Set when a model download's answer started a pass renewal (CleanStreamDeviceProof.checkAnswer). */
    @Volatile private var renewedDuringDownload = false

    /** True when both files are there with the right size (cheap; for the settings screen). */
    fun looksDownloaded(context: Context): Boolean =
        SIZES.all { (name, size) -> File(dir(context), name).let { it.isFile && it.length() == size } }

    /**
     * Downloads [name] from [url] into [d], checked by size and SHA-256. Returns 0 when saved,
     * the HTTP status when the server refused, or -1 for any other failure (in [lastError]).
     */
    private fun download(d: File, name: String, sha: String, url: String, fromServer: Boolean): Int {
        val target = File(d, name)
        val part = File(d, "$name.part")
        var status = -1
        val ok = runCatching {
                val conn = URL(url).openConnection() as HttpURLConnection
                conn.connectTimeout = 20_000
                conn.readTimeout = 60_000
                conn.instanceFollowRedirects = true
                var sentPass = ""
                if (fromServer) {
                    conn.setRequestProperty("X-CleanStream-Device", CleanStreamSettings.appId)
                    sentPass = CleanStreamDeviceProof.addHeader(conn)
                    CleanStreamSettings.current.editorKey.takeIf { it.isNotBlank() }?.let {
                        conn.setRequestProperty("X-CleanStream-Editor", it)
                    }
                }
                try {
                    val code = conn.responseCode
                    if (fromServer && CleanStreamDeviceProof.checkAnswer(conn, sentPass, CleanStreamSettings.current.serverUrl)) {
                        renewedDuringDownload = true
                    }
                    if (code !in 200..299) {
                        status = code
                        // The server's own reason, e.g. "model file missing on the server"
                        val why = runCatching {
                            conn.errorStream?.bufferedReader()?.use { it.readText() }
                                ?.let { org.json.JSONObject(it).optString("error") }
                        }.getOrNull()?.takeIf { it.isNotBlank() }
                        error(if (why != null) "HTTP $code: $why" else "HTTP $code")
                    }
                    // GitHub can answer with a web page (sign-in, error) instead of the file,
                    // as NudeNet's own link did in build 211: say so in the report
                    val type = conn.contentType.orEmpty()
                    if (type.startsWith("text/")) error("got a web page ($type) instead of the file")
                    conn.inputStream.use { input -> part.outputStream().use { input.copyTo(it, 64 * 1024) } }
                } finally {
                    conn.disconnect()
                }
                val expected = SIZES.getValue(name)
                if (part.length() != expected) {
                    val looksLikePage = runCatching {
                        part.inputStream().use { input ->
                            val start = ByteArray(256)
                            val n = input.read(start).coerceAtLeast(0)
                            String(start, 0, n).trimStart().startsWith("<")
                        }
                    }.getOrDefault(false)
                    error(
                        if (looksLikePage) "got a web page (${part.length()} bytes) instead of the file"
                        else "got ${part.length()} bytes instead of $expected"
                    )
                }
                if (sha256(part) != sha) error("the downloaded file does not match its SHA-256")
                if (!part.renameTo(target)) error("could not save the file")
            }.onFailure {
                part.delete()
                lastError = "download $name: ${it.javaClass.simpleName}: ${it.message?.take(160)}"
                Log.w(TAG, "Scene model download failed: ${it.message}")
            }.isSuccess
        return if (ok) 0 else status
    }

    private fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /*
     * Safety step, as for NudeNet: until the model has worked 3 times on this app version,
     * a flag is written around each load or run. Found still set at the next start (and
     * Android recorded a crash or freeze since) = the app closed during it, so the setting
     * is turned off and a report is sent instead of crashing again.
     */
    private const val GUARD_PREFS = "cleanstream_scene_guard"
    private const val KEY_RUNNING = "running"
    private const val KEY_RUNNING_AT = "running_at"
    private const val KEY_RUNNING_VERSION = "running_version"
    private const val KEY_OK = "ok_runs_"
    private const val OK_RUNS = 3

    private fun guardPrefs(context: Context) =
        context.applicationContext.getSharedPreferences(GUARD_PREFS, Context.MODE_PRIVATE)

    private fun guarded(context: Context) = guardPrefs(context).getInt(KEY_OK + BuildConfig.VERSION_CODE, 0) < OK_RUNS

    private fun <T> guard(context: Context, block: () -> T): T {
        if (!guarded(context)) return block()
        val prefs = guardPrefs(context)
        prefs.edit().putLong(KEY_RUNNING_AT, System.currentTimeMillis())
            .putInt(KEY_RUNNING_VERSION, BuildConfig.VERSION_CODE).putBoolean(KEY_RUNNING, true).commit()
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

    private fun closedDuringLastRun(context: Context): Boolean {
        val prefs = guardPrefs(context)
        if (!prefs.getBoolean(KEY_RUNNING, false)) return false
        prefs.edit().putBoolean(KEY_RUNNING, false).commit()
        if (prefs.getInt(KEY_RUNNING_VERSION, -1) != BuildConfig.VERSION_CODE) return false
        val since = prefs.getLong(KEY_RUNNING_AT, 0L)
        val crashed = if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.R) true else runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
            am.getHistoricalProcessExitReasons(context.packageName, 0, 5).any { exit ->
                exit.timestamp >= since && exit.reason in setOf(
                    android.app.ApplicationExitInfo.REASON_CRASH_NATIVE,
                    android.app.ApplicationExitInfo.REASON_CRASH,
                    android.app.ApplicationExitInfo.REASON_ANR,
                )
            }
        }.getOrDefault(true)
        if (!crashed) return false
        runCatching { CleanStreamSettings.setAiScenesEnabled(false) }
        CrashRecorder.recordHandled(
            "AI scenes",
            IllegalStateException("The app closed during the scene model; the AI scenes setting was turned off"),
        )
        return true
    }

    /** Loads the model and head (after [ensureDownloaded]); null when it can't run here. */
    private fun ready(context: Context): Pair<OrtSession, AiSceneHead>? {
        if (failed) return null
        val s = session
        val h = head
        if (s != null && h != null) return s to h
        return synchronized(this) {
            if (session == null && closedDuringLastRun(context)) {
                failed = true
                lastError = "the app closed during the last scene check; setting turned off"
                return@synchronized null
            }
            runCatching {
                val d = dir(context)
                val loadedHead = head ?: loadHead(context).also { head = it }
                val loadedSession = session ?: guard(context) {
                    val options = OrtSession.SessionOptions().apply {
                        // Two threads (on the filter's own low-priority thread, which they
                        // inherit): leave the other cores to the player
                        setIntraOpNumThreads(2)
                    }
                    OrtEnvironment.getEnvironment().createSession(File(d, ENCODER).absolutePath, options)
                }.also { session = it }
                loadedSession to loadedHead
            }.onFailure {
                failed = true
                lastError = "model load: ${it.javaClass.simpleName}: ${it.message?.take(200)}"
                Log.w(TAG, "Scene model could not be loaded: ${it.message}")
                CrashRecorder.recordHandled("AI scenes (model load)", it)
            }.getOrNull()
        }
    }

    /** The trained head when one is saved and valid, else the prompt head. */
    private fun loadHead(context: Context): AiSceneHead {
        val trained = File(dir(context), TRAINED_HEAD)
        if (trained.isFile) {
            runCatching { parseHead(trained.readText()) }.getOrNull()?.takeIf { validHead(it) }?.let {
                headVersion = context.getSharedPreferences(HEAD_PREFS, Context.MODE_PRIVATE).getInt(KEY_VERSION, 0)
                return it
            }
            trained.delete()
        }
        headVersion = 0
        // The first head with more look-alikes for "safe" (fighters, bare chests, athletes,
        // swimmers; v3 also hugging, dancing, beachwear, makeup; v4 faces close together without a kiss), built into the app; the downloaded first head only if it can't be read
        // (Troy 8:30, a bare-chested fighter, scored 88 as sex with the old one, build 236)
        runCatching {
            context.applicationContext.assets.open(BUILT_IN_HEAD).bufferedReader().use { it.readText() }
        }.mapCatching { parseHead(it) }.getOrNull()?.takeIf { validHead(it) }?.let {
            firstHeadName = "4"
            return it
        }
        firstHeadName = "1"
        return parseHead(File(dir(context), HEAD).readText())
    }

    /** Which first head is in use ("4" = built into the app, "1" = the downloaded one), for the report. */
    @Volatile var firstHeadName: String = "4"
        private set

    private fun validHead(h: AiSceneHead): Boolean =
        h.classes == listOf("safe", "kissing", "nudity", "sex") && h.rows.isNotEmpty() &&
            h.rows.all { r -> r.size == 512 && r.all { it.isFinite() } } && h.rowBias.all { it.isFinite() } &&
            h.rowClass.all { it in h.classes.indices } && h.scale.isFinite()

    /**
     * Asks the skip server which head the TVs should use (at most every 6 hours) and saves
     * a newer trained one. Runs on a background thread. The new head is used from the next
     * picture on.
     */
    fun refreshHead(context: Context, serverUrl: String) {
        val prefs = context.applicationContext.getSharedPreferences(HEAD_PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (now - prefs.getLong(KEY_CHECKED_AT, 0L) < HEAD_CHECK_EVERY_MS) return
        val have = prefs.getInt(KEY_VERSION, 0)
        runCatching {
            val conn = URL("${serverUrl.trimEnd('/')}/api/scene-head?have=$have").openConnection() as HttpURLConnection
            // Trained heads are only for the genuine app (and editors)
            conn.setRequestProperty("X-CleanStream-Device", CleanStreamSettings.appId)
            val sentPass = CleanStreamDeviceProof.addHeader(conn)
            CleanStreamSettings.current.editorKey.takeIf { it.isNotBlank() }?.let {
                conn.setRequestProperty("X-CleanStream-Editor", it)
            }
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            val text = try {
                val code = conn.responseCode
                CleanStreamDeviceProof.checkAnswer(conn, sentPass, serverUrl)
                if (code !in 200..299) error("HTTP $code")
                conn.inputStream.bufferedReader().use { it.readText() }
            } finally {
                conn.disconnect()
            }
            val json = org.json.JSONObject(text)
            val version = json.optInt("version", 0)
            val trained = File(dir(context).apply { mkdirs() }, TRAINED_HEAD)
            when {
                version == 0 -> {
                    // Back to the first head
                    if (trained.delete() || have != 0) {
                        prefs.edit().putInt(KEY_VERSION, 0).apply()
                        synchronized(this) { head = null }
                    }
                }
                version != have && json.has("head") -> {
                    val headText = json.getJSONObject("head").toString()
                    val parsed = parseHead(headText)
                    if (!validHead(parsed)) error("the new head is not valid")
                    val part = File(trained.parentFile, "$TRAINED_HEAD.part")
                    part.writeText(headText)
                    if (!part.renameTo(trained)) error("could not save the new head")
                    prefs.edit().putInt(KEY_VERSION, version).apply()
                    synchronized(this) { head = null }
                }
            }
            prefs.edit().putLong(KEY_CHECKED_AT, now).apply()
        }.onFailure {
            Log.w(TAG, "Scene head check failed: ${it.message}")
        }
    }

    private fun parseHead(text: String): AiSceneHead {
        val json = org.json.JSONObject(text)
        val classes = json.getJSONArray("classes").let { a -> List(a.length()) { a.getString(it) } }
        val rowsJson = json.getJSONArray("rows")
        val rows = ArrayList<FloatArray>(rowsJson.length())
        val rowClass = IntArray(rowsJson.length())
        val rowBias = FloatArray(rowsJson.length())
        for (r in 0 until rowsJson.length()) {
            val row = rowsJson.getJSONObject(r)
            val w = row.getJSONArray("w")
            rows += FloatArray(w.length()) { w.getDouble(it).toFloat() }
            rowClass[r] = row.getInt("c")
            rowBias[r] = row.optDouble("b", 0.0).toFloat()
        }
        return AiSceneHead(classes, json.optDouble("scale", 100.0).toFloat(), rows, rowClass, rowBias)
    }

    /** Scores per kind for a picture, and each part's embedding (for teaching the head). */
    class Result(val scores: Map<AiSceneKind, Float>, val embeddings: List<FloatArray>)

    /** Scores per kind for [bitmap] (any size); null when the model can't run. */
    fun score(context: Context, bitmap: Bitmap): Map<AiSceneKind, Float>? = scoreDetailed(context, bitmap)?.scores

    /** Like [score], with the embedding of each part (one, or three for a wide picture). */
    fun scoreDetailed(
        context: Context,
        bitmap: Bitmap,
        /**
         * NuvioTv-Clean: called with the middle part's scores before the sides of a wide picture
         * are scored, so a flagged picture can be blurred about a second sooner (each part took
         * about 0.6 s on a Google TV Streamer, Troy build 254).
         */
        onMiddle: ((Map<AiSceneKind, Float>) -> Unit)? = null,
    ): Result? {
        val (s, _) = ready(context) ?: return null
        // The head can be swapped by refreshHead: load the current one
        val h = head ?: ready(context)?.second ?: return null
        return runCatching {
            val w = bitmap.width
            val ht = bitmap.height
            val side = minOf(w, ht)
            val lefts = if (w > ht * 1.9f) listOf(0, (w - side) / 2, w - side) else listOf((w - side) / 2)
            val tops = (ht - side) / 2
            val best = HashMap<AiSceneKind, Float>()
            val embeddings = arrayOfNulls<FloatArray>(lefts.size)
            // The middle part first (the embeddings stay in left-to-right order)
            val order = if (lefts.size == 3) listOf(1, 0, 2) else lefts.indices.toList()
            for (index in order) {
                val left = lefts[index]
                val part = Bitmap.createBitmap(bitmap, left, tops, side, side)
                val scaled = Bitmap.createScaledBitmap(part, SIZE, SIZE, true)
                if (part !== bitmap && part !== scaled) part.recycle()
                val embedding = try { embed(context, s, scaled) } finally { if (scaled !== bitmap) scaled.recycle() }
                embeddings[index] = embedding
                CleanStreamSceneRules.kindScores(CleanStreamSceneRules.score(h, embedding)).forEach { (k, v) ->
                    if (v > (best[k] ?: 0f)) best[k] = v
                }
                if (index == 1 && lefts.size == 3) onMiddle?.let { cb -> runCatching { cb(best.toMap()) } }
            }
            Result(best.toMap(), embeddings.filterNotNull())
        }.onFailure {
            lastError = "picture: ${it.javaClass.simpleName}: ${it.message?.take(200)}"
            Log.w(TAG, "Scene model failed on a picture: ${it.message}")
            CrashRecorder.recordHandled("AI scenes (picture)", it)
        }.onSuccess { countGoodRun(context) }.getOrNull()
    }

    private fun embed(context: Context, session: OrtSession, scaled: Bitmap): FloatArray {
        val pixels = IntArray(SIZE * SIZE)
        scaled.getPixels(pixels, 0, SIZE, 0, 0, SIZE, SIZE)
        val plane = SIZE * SIZE
        val input = FloatBuffer.allocate(3 * plane)
        for (i in 0 until plane) {
            val p = pixels[i]
            input.put(i, (((p shr 16) and 0xFF) / 255f - MEAN[0]) / STD[0])
            input.put(plane + i, (((p shr 8) and 0xFF) / 255f - MEAN[1]) / STD[1])
            input.put(2 * plane + i, ((p and 0xFF) / 255f - MEAN[2]) / STD[2])
        }
        val env = OrtEnvironment.getEnvironment()
        val inputName = session.inputNames.first()
        return OnnxTensor.createTensor(env, input, longArrayOf(1, 3, SIZE.toLong(), SIZE.toLong())).use { tensor ->
            guard(context) { session.run(mapOf(inputName to tensor)) }.use { result ->
                @Suppress("UNCHECKED_CAST")
                (result[0].value as Array<FloatArray>)[0]
            }
        }
    }
}
