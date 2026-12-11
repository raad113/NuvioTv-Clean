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
 * Registers at app start (on a background thread), again every 7 days; after a failure,
 * tries again a day later.
 */
object CleanStreamDeviceProof {
    private const val TAG = "CleanStreamProof"
    private const val PREFS = "cleanstream_proof"
    private const val KEY_TOKEN = "token"
    private const val KEY_EXPIRES = "expires_at"
    private const val KEY_REGISTERED_AT = "registered_at"
    private const val KEY_FAILED_AT = "failed_at"
    private const val KEY_REASON = "reason"
    private const val ALIAS = "cleanstream_proof"
    private const val DAY_MS = 24 * 60 * 60 * 1000L
    private const val RENEW_MS = 7 * DAY_MS
    private const val RETRY_MS = DAY_MS
    /** The server's pass lasts 30 days; one day less here, whatever the TV's clock says. */
    private const val PASS_MS = 29 * DAY_MS
    private const val TIMEOUT_MS = 20_000

    @Volatile private var prefs: SharedPreferences? = null
    private val lock = Any()

    fun init(context: Context) {
        if (prefs == null) prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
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

    /** Adds this TV's pass to a request to the skip server. */
    fun addHeader(connection: HttpURLConnection) {
        token.takeIf { it.isNotEmpty() }?.let { connection.setRequestProperty("X-CleanStream-Token", it) }
    }

    /** Gets a pass when there is none or it is a week old. Background thread only. */
    fun ensureRegistered(context: Context, serverUrl: String) = synchronized(lock) {
        init(context)
        val p = prefs ?: return@synchronized
        val now = System.currentTimeMillis()
        if (token.isNotEmpty() && now - p.getLong(KEY_REGISTERED_AT, 0L) in 0 until RENEW_MS) return@synchronized
        if (now - p.getLong(KEY_FAILED_AT, 0L) in 0 until RETRY_MS) return@synchronized
        if (CleanStreamSettings.appId.isBlank()) return@synchronized
        val base = serverUrl.trimEnd('/')
        val failure: String? = try {
            val (challengeCode, challengeText) = http("GET", "$base/api/device/challenge", null)
            if (challengeCode !in 200..299 || challengeText == null) {
                "the server did not answer (HTTP $challengeCode)"
            } else {
                val challenge = JSONObject(challengeText).getString("challenge")
                val chain = attestationChain(Base64.decode(challenge, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING))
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
                        .remove(KEY_FAILED_AT)
                        .remove(KEY_REASON)
                        .apply()
                    null
                } else {
                    text?.let { runCatching { JSONObject(it).optString("error") }.getOrNull() }?.takeIf { it.isNotBlank() }
                        ?: "HTTP $code"
                }
            }
        } catch (e: Throwable) {
            // A box without a secure chip, or one that can't attest, throws here
            "${e.javaClass.simpleName}: ${e.message?.take(100)}"
        }
        if (failure != null) {
            Log.w(TAG, "Could not prove this is the genuine app: $failure")
            p.edit().putLong(KEY_FAILED_AT, now).putString(KEY_REASON, failure).apply()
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
