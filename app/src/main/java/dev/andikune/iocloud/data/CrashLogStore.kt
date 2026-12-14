package dev.andikune.iocloud.data

import android.content.Context
import android.os.Build
import android.os.Process
import java.io.File
import java.io.FileOutputStream
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Keeps only the newest uncaught app crash. Writing is synchronous and replaces
 * the previous report so a later crash always becomes the report shown at launch.
 */
object CrashLogStore {
    private const val FILE_NAME = "latest_crash.log"
    private val lock = Any()

    fun install(context: Context) {
        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        if (previous is CrashLogExceptionHandler) return
        Thread.setDefaultUncaughtExceptionHandler(
            CrashLogExceptionHandler(appContext, previous)
        )
    }

    fun read(context: Context): String? = synchronized(lock) {
        val file = File(context.filesDir, FILE_NAME)
        if (!file.isFile || file.length() <= 0L) null
        else runCatching { file.readText(Charsets.UTF_8) }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    fun delete(context: Context): Boolean = synchronized(lock) {
        val file = File(context.filesDir, FILE_NAME)
        !file.exists() || file.delete()
    }

    private class CrashLogExceptionHandler(
        private val context: Context,
        private val previous: Thread.UncaughtExceptionHandler?
    ) : Thread.UncaughtExceptionHandler {
        override fun uncaughtException(thread: Thread, throwable: Throwable) {
            runCatching { writeLatestCrash(context, thread, throwable) }
            previous?.uncaughtException(thread, throwable)
        }
    }

    private fun writeLatestCrash(context: Context, thread: Thread, throwable: Throwable) {
        val stack = StringWriter()
        PrintWriter(stack).use { throwable.printStackTrace(it) }
        val packageInfo = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0)
        }.getOrNull()
        val report = buildString {
            appendLine("iOCLOUD — LOG CRASH TERBARU")
            appendLine("Waktu: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(Date())}")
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
        val file = File(context.filesDir, FILE_NAME)
        synchronized(lock) {
            FileOutputStream(file, false).use { output ->
                output.write(report.toByteArray(Charsets.UTF_8))
                output.fd.sync()
            }
        }
    }
}
