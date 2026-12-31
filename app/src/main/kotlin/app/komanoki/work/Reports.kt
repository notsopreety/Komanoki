package app.komanoki.work

import android.content.Context
import android.content.Intent
import android.os.Build
import app.komanoki.BuildConfig
import java.io.File
import java.util.Date

/** Keeps the last crash on the device, for the user to share if they want to. Nothing is ever sent by itself. */
object Reports {
    private fun file(context: Context) = File(context.filesDir, "last-crash.txt")

    fun install(context: Context) {
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            runCatching { file(context).writeText("${Date()}\n${e.stackTraceToString().take(20_000)}") }
            before?.uncaughtException(thread, e)
        }
    }

    fun take(context: Context): String? = file(context).takeIf { it.isFile && System.currentTimeMillis() - it.lastModified() < 60_000 }?.readText()

    fun share(context: Context) {
        val text = buildString {
            appendLine("Komanoki ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine("Android ${Build.VERSION.RELEASE}, ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine()
            appendLine(file(context).takeIf { it.isFile }?.readText() ?: "No crash recorded.")
        }
        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
