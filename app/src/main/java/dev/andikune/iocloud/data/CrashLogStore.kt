package dev.andikune.iocloud.data

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.Process
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Stores only the newest crash. Java/Kotlin exceptions are written by the
 * uncaught-exception handler; Android 11+ exit history also supplies native
 * crash and ANR diagnostics that cannot be caught by a Java exception handler.
 */
object CrashLogStore {
    private const val FILE_NAME = "latest_crash.log"
    private const val PREFS_NAME = "crash_log_state"
    private const val LAST_HANDLED_EXIT = "last_handled_exit_timestamp"
    private val lock = Any()

    fun install(context: Context) {
        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        if (previous is CrashLogExceptionHandler) return
        Thread.setDefaultUncaughtExceptionHandler(CrashLogExceptionHandler(appContext, previous))
    }

    fun loadLatest(context: Context): String? {
        val existing = read(context)
        if (existing != null) return existing
        captureSystemCrashIfAvailable(context)
        return read(context)
    }

    fun read(context: Context): String? = synchronized(lock) {
        val file = File(context.filesDir, FILE_NAME)
        if (!file.isFile || file.length() <= 0L) null
        else runCatching { file.readText(Charsets.UTF_8) }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    fun delete(context: Context): Boolean = synchronized(lock) {
        markLatestSystemExitHandled(context)
        val file = File(context.filesDir, FILE_NAME)
        !file.exists() || file.delete()
    }

    private class CrashLogExceptionHandler(
        private val context: Context,
        private val previous: Thread.UncaughtExceptionHandler?
    ) : Thread.UncaughtExceptionHandler {
        override fun uncaughtException(thread: Thread, throwable: Throwable) {
            runCatching { writeJavaCrash(context, thread, throwable) }
            if (previous != null) {
                previous.uncaughtException(thread, throwable)
            } else {
                Process.killProcess(Process.myPid())
                kotlin.system.exitProcess(10)
            }
        }
    }

    private fun captureSystemCrashIfAvailable(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val lastHandled = prefs.getLong(LAST_HANDLED_EXIT, 0L)
        val exit = runCatching {
            manager.getHistoricalProcessExitReasons(context.packageName, 0, 10)
                .asSequence()
                .filter {
                    it.reason == ApplicationExitInfo.REASON_CRASH ||
                        it.reason == ApplicationExitInfo.REASON_CRASH_NATIVE ||
                        it.reason == ApplicationExitInfo.REASON_ANR
                }
                .filter { it.timestamp > lastHandled }
                .maxByOrNull { it.timestamp }
        }.getOrNull() ?: return

        val reason = when (exit.reason) {
            ApplicationExitInfo.REASON_CRASH -> "CRASH (Java/Kotlin)"
            ApplicationExitInfo.REASON_CRASH_NATIVE -> "CRASH NATIVE"
            ApplicationExitInfo.REASON_ANR -> "ANR / aplikasi tidak merespons"
            else -> "CRASH"
        }
        val trace = runCatching {
            exit.traceInputStream?.use { input ->
                val buffer = ByteArray(64 * 1024)
                val output = ByteArrayOutputStream()
                while (output.size() < 1024 * 1024) {
                    val count = input.read(buffer, 0, minOf(buffer.size, 1024 * 1024 - output.size()))
                    if (count <= 0) break
                    output.write(buffer, 0, count)
                }
                output.toString(Charsets.UTF_8.name())
            }
        }.getOrNull().orEmpty()

        val report = buildString {
            appendLine("iOCLOUD — LOG CRASH TERBARU")
            appendLine("Waktu: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(Date(exit.timestamp))}")
            appendLine("Jenis: $reason")
            appendLine("Proses: ${exit.processName}")
            appendLine("PID: ${exit.pid}")
            appendLine("Status proses: ${exit.status}")
            appendLine("Deskripsi: ${exit.description ?: "Tidak tersedia"}")
            appendLine("Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
            appendLine("Perangkat: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine()
            appendLine("TRACE SISTEM")
            appendLine(if (trace.isBlank()) "Android tidak menyediakan trace untuk kejadian ini." else trace)
        }
        if (writeReport(context, report)) {
            prefs.edit().putLong(LAST_HANDLED_EXIT, exit.timestamp).apply()
        }
    }

    private fun markLatestSystemExitHandled(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return
        val latest = runCatching {
            manager.getHistoricalProcessExitReasons(context.packageName, 0, 10)
                .maxOfOrNull { it.timestamp } ?: 0L
        }.getOrDefault(0L)
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putLong(LAST_HANDLED_EXIT, latest).commit()
    }

    private fun writeJavaCrash(context: Context, thread: Thread, throwable: Throwable) {
        val stack = StringWriter()
        PrintWriter(stack).use { throwable.printStackTrace(it) }
        val packageInfo = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0)
        }.getOrNull()
        val report = buildString {
            appendLine("iOCLOUD — LOG CRASH TERBARU")
            appendLine("Waktu: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(Date())}")
            appendLine("Jenis: CRASH (Java/Kotlin)")
            appendLine("Aplikasi: ${context.packageName}")
            appendLine("Versi: ${packageInfo?.versionName ?: "tidak diketahui"} (${packageInfo?.versionCode ?: 0})")
            appendLine("Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
            appendLine("Perangkat: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("PID: ${Process.myPid()}")
            appendLine("Thread: ${thread.name}")
            appendLine()
            appendLine("PENYEBAB DAN STACK TRACE")
            append(stack.toString())
        }
        writeReport(context, report)
    }

    private fun writeReport(context: Context, report: String): Boolean = synchronized(lock) {
        runCatching {
            val file = File(context.filesDir, FILE_NAME)
            FileOutputStream(file, false).use { output ->
                output.write(report.toByteArray(Charsets.UTF_8))
                output.fd.sync()
            }
        }.isSuccess
    }
}
