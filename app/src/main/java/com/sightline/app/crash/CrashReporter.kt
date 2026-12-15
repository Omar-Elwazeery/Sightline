package com.sightline.app.crash

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Offline crash catcher. Uncaught JVM exceptions are written to a local file; on the next
 * launch [pendingReport] returns it so the app can show it instead of crashing again.
 * Native crashes and ANRs (which the JVM handler cannot see) are picked up from the
 * system's ApplicationExitInfo on Android 11+. Nothing ever leaves the device.
 */
object CrashReporter {
    private const val DIR = "crash"
    private const val FILE = "last_crash.txt"
    private const val PREFS = "crash_reporter"
    private const val KEY_LAST_EXIT_TS = "last_seen_exit_ts"

    @Volatile
    private var installed = false

    fun install(context: Context) {
        if (installed) return
        installed = true
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching { write(app, buildJvmReport(app, thread, throwable)) }
            previous?.uncaughtException(thread, throwable)
        }
    }

    /** The report to show, or null if the last run ended normally. */
    fun pendingReport(context: Context): String? {
        val file = reportFile(context)
        if (file.exists()) {
            return runCatching { file.readText() }.getOrNull()?.takeIf { it.isNotBlank() }
        }
        return systemExitReport(context)
    }

    /** Forget the current report (and mark any system exit records as seen). */
    fun clear(context: Context) {
        runCatching { reportFile(context).delete() }
        markSystemExitsSeen(context)
    }

    private fun reportFile(context: Context) = File(File(context.filesDir, DIR), FILE)

    private fun write(context: Context, text: String) {
        val file = reportFile(context)
        file.parentFile?.mkdirs()
        file.writeText(text)
        // A JVM crash also produces an exit record next launch; don't report it twice.
        markSystemExitsSeen(context, System.currentTimeMillis() + 60_000)
    }

    private fun buildJvmReport(context: Context, thread: Thread, throwable: Throwable): String {
        val sw = StringWriter()
        throwable.printStackTrace(PrintWriter(sw))
        return header(context, "Java/Kotlin exception on thread \"${thread.name}\"") + sw.toString()
    }

    private fun systemExitReport(context: Context): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return runCatching {
            val am = context.getSystemService(ActivityManager::class.java) ?: return null
            val lastSeen = prefs(context).getLong(KEY_LAST_EXIT_TS, 0L)
            val exit = am.getHistoricalProcessExitReasons(context.packageName, 0, 5)
                .firstOrNull {
                    it.timestamp > lastSeen && it.reason in setOf(
                        ApplicationExitInfo.REASON_CRASH,
                        ApplicationExitInfo.REASON_CRASH_NATIVE,
                        ApplicationExitInfo.REASON_ANR,
                        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE
                    )
                } ?: return null
            val kind = when (exit.reason) {
                ApplicationExitInfo.REASON_CRASH_NATIVE -> "Native crash"
                ApplicationExitInfo.REASON_ANR -> "App not responding (ANR)"
                ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "Initialization failure"
                else -> "Crash"
            }
            val trace = if (exit.reason == ApplicationExitInfo.REASON_ANR) {
                runCatching {
                    exit.traceInputStream?.bufferedReader()?.use { it.readText().take(60_000) }
                }.getOrNull()
            } else null
            buildString {
                append(header(context, kind, exit.timestamp))
                append("Description: ").append(exit.description ?: "(none)").append('\n')
                append("Status: ").append(exit.status).append('\n')
                append("Importance: ").append(exit.importance).append('\n')
                if (trace != null) append('\n').append(trace)
            }
        }.getOrNull()
    }

    private fun markSystemExitsSeen(context: Context, atLeast: Long = 0L) {
        var latest = atLeast
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                context.getSystemService(ActivityManager::class.java)
                    ?.getHistoricalProcessExitReasons(context.packageName, 0, 5)
                    ?.maxOfOrNull { it.timestamp }
                    ?.let { latest = maxOf(latest, it) }
            }
        }
        if (latest == 0L) latest = System.currentTimeMillis()
        prefs(context).edit().putLong(KEY_LAST_EXIT_TS, latest).commit()
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun header(context: Context, kind: String, timeMs: Long = System.currentTimeMillis()): String {
        val version = runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode
            else @Suppress("DEPRECATION") info.versionCode.toLong()
            "${info.versionName} ($code)"
        }.getOrDefault("?")
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(Date(timeMs))
        return buildString {
            append("Sightline crash report\n")
            append("Type: ").append(kind).append('\n')
            append("Time: ").append(time).append('\n')
            append("App: ").append(version).append('\n')
            append("Device: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
                .append(" (").append(Build.DEVICE).append(")\n")
            append("Android: ").append(Build.VERSION.RELEASE).append(" (SDK ")
                .append(Build.VERSION.SDK_INT).append(")\n")
            append("Build: ").append(Build.DISPLAY).append('\n')
            append("ABIs: ").append(Build.SUPPORTED_ABIS.joinToString()).append("\n\n")
        }
    }
}
