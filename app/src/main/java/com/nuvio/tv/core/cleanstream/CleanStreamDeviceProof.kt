package com.nuvio.tv.core.cleanstream

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * NuvioTv-Clean: proves to the skip server that this is the genuine Nuvio Clean
 * (the owner's choice, December 2026: only the genuine app changes shared data and
 * gets the AI's trained parts).
 *
 * Android key attestation: the TV's secure chip makes a key with the server's one-time
 * challenge baked in and signs a certificate chain saying which app made it (package and
 * signing certificate). The server checks the chain against Google's roots and gives a
 * pass, sent with every request as X-CleanStream-Token. TVs that can't prove it (no
 * secure chip, not Google-certified) keep working; the server only holds their marks.
 *
 * Registers at app start (on a background thread), again every 7 days. After a failure it
 * tries again in 15 minutes when the trouble passes (no network yet, server busy), else a
 * day later (CleanStreamProofRules); requests to the server start that retry when it is due.
 */
object CleanStreamDeviceProof {
    private const val TAG = "CleanStreamProof"
    private const val PREFS = "cleanstream_proof"
    private const val KEY_TOKEN = "token"
    private const val KEY_EXPIRES = "expires_at"
    private const val KEY_REGISTERED_AT = "registered_at"
    private const val KEY_RETRY_AT = "retry_at"
    private const val KEY_REASON = "reason"
    private const val KEY_RENEWED_AT = "renewed_at"
    private const val ALIAS = "cleanstream_proof"
    private const val DAY_MS = 24 * 60 * 60 * 1000L
    private const val RENEW_MS = 7 * DAY_MS
    /** The server's pass lasts 30 days; one day less here, whatever the TV's clock says. */
    private const val PASS_MS = 29 * DAY_MS
    private const val TIMEOUT_MS = 20_000

    @Volatile private var prefs: SharedPreferences? = null
    @Volatile private var appContext: Context? = null
    private val lock = Any()
    private val retrying = java.util.concurrent.atomic.AtomicBoolean(false)

    fun init(context: Context) {
        if (appContext == null) appContext = context.applicationContext
        if (prefs == null) prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    /**
     * Called with every request to the server: when this TV has no pass and a retry is due,
     * tries again on a background thread of its own (never blocking the request).
     */
    fun retryInBackgroundIfDue(serverUrl: String) {
        val p = prefs ?: return
        val context = appContext ?: return
        if (token.isNotEmpty() || p.getLong(KEY_RETRY_AT, 0L) > System.currentTimeMillis()) return
        if (!retrying.compareAndSet(false, true)) return
        Thread({
            try { runCatching { ensureRegistered(context, serverUrl) } } finally { retrying.set(false) }
        }, "cleanstream-proof-retry").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()
    }

    /** This TV's pass, or "" when it has none (yet) or it ran out. */
    val token: String
        get() {
            val p = prefs ?: return ""
            val t = p.getString(KEY_TOKEN, null).orEmpty()
            return if (t.isNotEmpty() && p.getLong(KEY_EXPIRES, 0L) > System.currentTimeMillis()) t else ""
        }

    /** For the sync report: "proven until 2027-01-09", "not proven: <why>" or "not checked yet". */
    val status: String
        get() {
            val p = prefs ?: return "not checked yet"
            if (token.isNotEmpty()) {
                val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(p.getLong(KEY_EXPIRES, 0L)))
                return "proven until $day"
            }
            return p.getString(KEY_REASON, null)?.let { "not proven: $it" } ?: "not checked yet"
        }

    val notProven: Boolean get() = status.startsWith("not proven")

    /** Adds this TV's pass to a request to the skip server; returns the pass sent ("" for none). */
    fun addHeader(connection: HttpURLConnection): String {
        val sent = token
        if (sent.isNotEmpty()) connection.setRequestProperty("X-CleanStream-Token", sent)
        return sent
    }

    /**
     * Reads the server's answer to a request sent with [sent] (after its response code):
     * "X-CleanStream-Proof: renew" means the server doesn't accept that pass (wiped after a
     * reset, or run out there), so it is dropped and a new one is asked for straight away,
     * not at the weekly check. Returns true when a renewal was started.
     */
    fun checkAnswer(connection: HttpURLConnection, sent: String, serverUrl: String): Boolean {
        val p = prefs ?: return false
        if (!connection.getHeaderField("X-CleanStream-Proof").equals("renew", ignoreCase = true)) return false
        val now = System.currentTimeMillis()
        synchronized(p) {
            if (!CleanStreamProofRules.renewNow(sent, token, p.getLong(KEY_RENEWED_AT, 0L), now)) return false
            Log.w(TAG, "The server no longer accepts this TV's pass; getting a new one")
            p.edit()
                .remove(KEY_TOKEN)
                .remove(KEY_EXPIRES)
                .remove(KEY_REGISTERED_AT)
                .remove(KEY_RETRY_AT)
                .putLong(KEY_RENEWED_AT, now)
                .putString(KEY_REASON, "the server no longer accepted the pass; getting a new one")
                .commit()
        }
        retryInBackgroundIfDue(serverUrl)
        return true
    }

    /** Gets a pass when there is none or it is a week old. Background thread only. */
    fun ensureRegistered(context: Context, serverUrl: String) = synchronized(lock) {
        init(context)
        val p = prefs ?: return@synchronized
        val now = System.currentTimeMillis()
        if (token.isNotEmpty() && now - p.getLong(KEY_REGISTERED_AT, 0L) in 0 until RENEW_MS) return@synchronized
        // A clock set back makes the wait end at once rather than last for days
        val retryAt = p.getLong(KEY_RETRY_AT, 0L)
        if (token.isEmpty() && retryAt > now && retryAt - now <= CleanStreamProofRules.LATER_MS) return@synchronized
        if (CleanStreamSettings.appId.isBlank()) return@synchronized
        val base = serverUrl.trimEnd('/')
        var kind: CleanStreamProofRules.Failure = CleanStreamProofRules.Failure.Network
        val failure: String? = try {
            val (challengeCode, challengeText) = http("GET", "$base/api/device/challenge", null)
            if (challengeCode !in 200..299 || challengeText == null) {
                kind = CleanStreamProofRules.Failure.Server(challengeCode, null)
                "the server did not answer (HTTP $challengeCode)"
            } else {
                val challenge = JSONObject(challengeText).getString("challenge")
                val chain = try {
                    attestationChain(Base64.decode(challenge, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING))
                } catch (e: Throwable) {
                    kind = CleanStreamProofRules.Failure.Device
                    throw e
                }
                val body = JSONObject()
                    .put("challenge", challenge)
                    .put("chain", JSONArray(chain))
                    .toString()
                val (code, text) = http("POST", "$base/api/device/register", body)
                val pass = text?.let { runCatching { JSONObject(it).optString("token") }.getOrNull() }.orEmpty()
                if (code == 201 && pass.isNotEmpty()) {
                    p.edit()
                        .putString(KEY_TOKEN, pass)
                        .putLong(KEY_EXPIRES, now + PASS_MS)
                        .putLong(KEY_REGISTERED_AT, now)
                        .remove(KEY_RETRY_AT)
                        .remove(KEY_REASON)
                        .apply()
                    null
                } else {
                    val reason = text?.let { runCatching { JSONObject(it).optString("error") }.getOrNull() }?.takeIf { it.isNotBlank() }
                    kind = CleanStreamProofRules.Failure.Server(code, reason)
                    reason ?: "HTTP $code"
                }
            }
        } catch (e: Throwable) {
            // A box without a secure chip, or one that can't attest, throws here
            "${e.javaClass.simpleName}: ${e.message?.take(100)}"
        }
        if (failure != null) {
            Log.w(TAG, "Could not prove this is the genuine app: $failure")
            p.edit()
                .putLong(KEY_RETRY_AT, now + CleanStreamProofRules.retryAfterMs(kind))
                .putString(KEY_REASON, failure)
                .apply()
        }
    }

    /** Makes a key in the secure chip with [challenge] baked in; its certificate chain, base64 DER, leaf first. */
    private fun attestationChain(challenge: ByteArray): List<String> {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (keyStore.containsAlias(ALIAS)) keyStore.deleteEntry(ALIAS)
        val generator = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore")
        generator.initialize(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
                .setDigests(KeyProperties.DIGEST_SHA256)
                .setAttestationChallenge(challenge)
                .build()
        )
        generator.generateKeyPair()
        val chain = keyStore.getCertificateChain(ALIAS) ?: error("no certificate chain")
        return chain.map { Base64.encodeToString(it.encoded, Base64.NO_WRAP) }
    }

    private fun http(method: String, url: String, jsonBody: String?): Pair<Int, String?> {
        val connection = URL(url).openConnection() as HttpURLConnection
        return try {
            connection.requestMethod = method
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("User-Agent", "NuvioTv-Clean")
            // The pass is bound to this install's app id
            connection.setRequestProperty("X-CleanStream-Device", CleanStreamSettings.appId)
            if (jsonBody != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(jsonBody.toByteArray(Charsets.UTF_8)) }
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            code to stream?.bufferedReader()?.use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }
}
