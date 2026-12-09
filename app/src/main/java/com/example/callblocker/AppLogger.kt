package com.example.callblocker

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object AppLogger {
    private const val FILE_NAME = "callblocker_full.log"
    private const val MAX_FILE_SIZE = 1_000_000L
    private const val MAX_LINES_TO_KEEP = 3000

    private val lock = Any()
    private var appContext: Context? = null

    fun init(context: Context) {
        appContext = context.applicationContext
        d("AppLogger", "Logger initialized")
    }

    fun d(tag: String, msg: String) = log("D", tag, msg, null)
    fun i(tag: String, msg: String) = log("I", tag, msg, null)
    fun w(tag: String, msg: String, t: Throwable? = null) = log("W", tag, msg, t)
    fun e(tag: String, msg: String, t: Throwable? = null) = log("E", tag, msg, t)

    private fun log(level: String, tag: String, msg: String, t: Throwable?) {
        val fullMsg = buildString {
            append(msg)
            if (t != null) {
                append("\n")
                append(t.stackTraceToString())
            }
        }

        when (level) {
            "D" -> Log.d(tag, fullMsg)
            "I" -> Log.i(tag, fullMsg)
            "W" -> Log.w(tag, fullMsg)
            "E" -> Log.e(tag, fullMsg)
            else -> Log.v(tag, fullMsg)
        }

        val ctx = appContext ?: return
        synchronized(lock) {
            try {
                val file = File(ctx.filesDir, FILE_NAME)
                if (file.exists() && file.length() > MAX_FILE_SIZE) {
                    rotate(file)
                }
                val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
                    .format(Date())
                file.appendText("$timestamp | $level | $tag | $fullMsg\n")
            } catch (_: Exception) {
            }
        }
    }

    private fun rotate(file: File) {
        try {
            val lines = file.readLines()
            val tail = if (lines.size > MAX_LINES_TO_KEEP) {
                lines.subList(lines.size - MAX_LINES_TO_KEEP, lines.size)
            } else {
                lines
            }
            file.writeText(tail.joinToString("\n") + "\n")
        } catch (_: Exception) {
        }
    }

    fun readLog(context: Context): String {
        return try {
            val file = File(context.filesDir, FILE_NAME)
            if (file.exists() && file.length() > 0L) file.readText() else ""
        } catch (_: Exception) {
            ""
        }
    }

    fun clearLog(context: Context) {
        try {
            File(context.filesDir, FILE_NAME).writeText("")
        } catch (_: Exception) {
        }
    }

    fun getLogFile(context: Context): File = File(context.filesDir, FILE_NAME)
}
