package com.abulolo.srtvideogenerator

import android.content.Context
import java.io.File

/** Remembers why the app closed, so the next start can show the reason. */
object CrashLog {
    private fun file(context: Context) = File(context.filesDir, "last_crash.txt")

    fun install(context: Context) {
        val app = context.applicationContext
        val old = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try { file(app).writeText("Thread: ${t.name}\n" + android.util.Log.getStackTraceString(e)) } catch (_: Throwable) {}
            old?.uncaughtException(t, e)
        }
    }

    fun read(context: Context): String? =
        try { file(context).takeIf { it.exists() }?.readText()?.take(2500) } catch (_: Throwable) { null }

    fun clear(context: Context) { try { file(context).delete() } catch (_: Throwable) {} }
}
