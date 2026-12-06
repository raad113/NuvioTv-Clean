package com.nuvio.tv.core.cleanstream

import android.content.Context
import android.os.Build
import android.util.Log
import com.nuvio.tv.BuildConfig
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * NuvioTv-Clean: keeps a short report of crashes and of errors that Nuvio Clean
 * caught, so a problem seen on a TV can be investigated afterwards.
 *
 * Reports go to the folder Reshaped's debug log page serves (Settings > Nuvio
 * Reshaped > AutoSync > debug log QR code), with names starting "autosync-"
 * so that page lists them. Only the newest few are kept. Reports contain the
 * app version, device model and the error's stack trace, nothing personal.
 */
object CrashRecorder {
    private const val TAG = "CrashRecorder"
    private const val MAX_REPORTS = 6

    @Volatile private var appContext: Context? = null

    private const val SENT_PREFS = "clean_crash_reports"
    private const val KEY_SENT = "sent_files"

    /** Call once from Application.onCreate, after other crash handlers are set up. */
    fun install(context: Context) {
        appContext = context.applicationContext
        CleanStreamSettings.init(context)
        // Crashes Java can't catch (inside the video player's or the AI's native code) and
        // freezes ("not responding"): Android keeps a record of why the app closed
        runCatching { recordSystemExits(context.applicationContext) }
        // Reports from a crash are sent on the next start (a crashing app cannot send reliably)
        sendPendingInBackground()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { write("crash", "Crash on thread ${thread.name}", error) }
            // Let Android (and any crash reporter) handle the crash as before
            previous?.uncaughtException(thread, error)
        }
    }

    /** When each kind of handled error was last recorded: the same one repeating is one report. */
    private val lastHandledAt = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private const val SAME_ERROR_QUIET_MS = 30 * 60_000L

    /** Record an error Nuvio Clean caught (the app keeps running), and send it if the viewer chose to. */
    fun recordHandled(where: String, error: Throwable) {
        Log.w(TAG, "Nuvio Clean error in $where", error)
        // An error that repeats (e.g. on every playback tick) is reported once in a while only,
        // so it does not use up the server's report allowance and block the sync report
        val kind = "$where|${error.javaClass.name}"
        val now = System.currentTimeMillis()
        val last = lastHandledAt[kind]
        if (last != null && now - last < SAME_ERROR_QUIET_MS) return
        lastHandledAt[kind] = now
        runCatching { write("error", "Handled error in $where", error) }
        sendPendingInBackground()
    }

    /**
     * Send reports not sent yet, when "Send crash reports" is on. Each report
     * is sent once; nothing is sent when the setting is off.
     */
    fun sendPendingInBackground() {
        val context = appContext ?: return
        if (!CleanStreamSettings.current.sendCrashReports) return
        Thread {
            runCatching {
                val prefs = context.getSharedPreferences(SENT_PREFS, Context.MODE_PRIVATE)
                val sent = prefs.getStringSet(KEY_SENT, emptySet()).orEmpty().toMutableSet()
                val dir = File(context.cacheDir, "autosync-debug")
                val reports = dir.listFiles { f -> f.name.startsWith("autosync-crash-") || f.name.startsWith("autosync-error-") }
                    .orEmpty()
                    .filter { it.name !in sent }
                    .sortedBy { it.name }
                for (file in reports) {
                    val kind = if (file.name.startsWith("autosync-crash-")) "crash" else "error"
                    if (CleanStreamClient.sendReportNow(kind, file.readText())) sent += file.name else break
                }
                // Forget names of reports that no longer exist
                val existing = dir.list()?.toSet().orEmpty()
                prefs.edit().putStringSet(KEY_SENT, sent.filter { it in existing }.toSet()).apply()
            }.onFailure { Log.w(TAG, "Could not send reports: ${it.message}") }
        }.apply { name = "clean-crash-reports"; isDaemon = true }.start()
    }

    private fun write(kind: String, title: String, error: Throwable) {
        val context = appContext ?: return
        val dir = File(context.cacheDir, "autosync-debug").apply { mkdirs() }
        val time = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val trace = StringWriter().also { error.printStackTrace(PrintWriter(it)) }.toString()
        val report = buildString {
            appendLine("Nuvio Clean $kind report")
            appendLine(title)
            appendLine("Time: $time")
            appendLine("App: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine()
            append(trace)
        }
        File(dir, "autosync-$kind-$time.txt").writeText(report)
        trimReports(dir)
    }

    /** Keep only the newest reports, by when they were written (names differ in shape). */
    private fun trimReports(dir: File) {
        dir.listFiles { f -> f.name.startsWith("autosync-crash-") || f.name.startsWith("autosync-error-") }
            ?.sortedByDescending { it.lastModified() }
            ?.drop(MAX_REPORTS)
            ?.forEach { it.delete() }
    }

    private const val KEY_LAST_EXIT = "last_exit_time"

    /**
     * NuvioTv-Clean: the app closed by a native crash or a freeze since the last start
     * (December 2026: playback crashed and no report came). Android 11+ only.
     */
    private fun recordSystemExits(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager ?: return
        val prefs = context.getSharedPreferences(SENT_PREFS, Context.MODE_PRIVATE)
        val last = prefs.getLong(KEY_LAST_EXIT, 0L)
        val exits = am.getHistoricalProcessExitReasons(context.packageName, 0, 10)
        if (last == 0L) {
            // First start with this step: only remember where the records end, so old
            // low-memory closings from before are not all reported at once
            exits.maxOfOrNull { it.timestamp }?.let { prefs.edit().putLong(KEY_LAST_EXIT, it).apply() }
            return
        }
        var newest = last
        val dir = File(context.cacheDir, "autosync-debug").apply { mkdirs() }
        for (exit in exits) {
            if (exit.timestamp <= last) continue
            newest = maxOf(newest, exit.timestamp)
            val reason = when (exit.reason) {
                android.app.ApplicationExitInfo.REASON_CRASH_NATIVE -> "native crash"
                android.app.ApplicationExitInfo.REASON_ANR -> "not responding (froze)"
                android.app.ApplicationExitInfo.REASON_LOW_MEMORY -> "closed for low memory"
                else -> continue // Java crashes are recorded by the handler below
            }
            val trace = runCatching {
                exit.traceInputStream?.use { input ->
                    val bytes = input.readBytes().let { if (it.size > 400_000) it.copyOf(400_000) else it }
                    if (exit.reason == android.app.ApplicationExitInfo.REASON_ANR) {
                        String(bytes, Charsets.UTF_8).take(30_000)
                    } else {
                        // A native crash record is binary: keep its readable parts
                        // (library and function names, the signal, the thread)
                        Regex("[\\x20-\\x7E]{6,}").findAll(String(bytes, Charsets.ISO_8859_1))
                            .map { it.value }
                            .filter { it.contains(".so") || it.contains("Java_") || it.contains("SIG") ||
                                it.contains("Abort") || it.contains("thread") || it.contains("com.nuvio") }
                            .distinct().take(120).joinToString("\n")
                    }
                }
            }.getOrNull().orEmpty()
            val time = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date(exit.timestamp))
            val report = buildString {
                appendLine("Nuvio Clean crash report")
                appendLine("App closed: $reason")
                appendLine("Time: $time")
                appendLine("App: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
                appendLine("Details: ${exit.description.orEmpty()}")
                appendLine()
                append(trace)
            }
            // The process id keeps two closings in the same second apart
            File(dir, "autosync-crash-sys-$time-${exit.pid}.txt").writeText(report)
        }
        trimReports(dir)
        if (newest != last) prefs.edit().putLong(KEY_LAST_EXIT, newest).apply()
    }
}
