package com.crossdarkrix.androscp

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * On-device diagnostics: a small append-only event log plus an
 * abnormal-exit detector. If the process dies while foregrounded
 * (OOM kill, native crash), a state file is left saying "running",
 * and the next launch offers the log full-screen so the user can
 * copy it and hand it over. Background kills by the system are
 * normal on Android and do not count.
 */
object Diag {
    private var dir: File? = null
    var prevAbnormal: Boolean = false
        private set
    var abnormalShown: Boolean = false

    private fun logFile() = File(dir, "diag.log")
    private fun stateFile() = File(dir, "run_state.txt")

    fun init(ctx: Context) {
        if (dir != null) return
        dir = ctx.filesDir
        try {
            prevAbnormal = stateFile().let { it.exists() && it.readText().trim() == "running" }
            val f = logFile()
            if (f.exists() && f.length() > 128_000) {
                val bytes = f.readBytes()
                f.writeBytes("...(log truncated)\n".toByteArray() +
                    bytes.copyOfRange(bytes.size - 64_000, bytes.size))
            }
        } catch (e: Exception) {
            // Diagnostics must never break the app.
        }
    }

    fun setForeground(fg: Boolean) {
        try {
            stateFile().writeText(if (fg) "running" else "background")
        } catch (e: Exception) {
        }
    }

    @Synchronized
    fun log(msg: String) {
        try {
            val d = dir ?: return
            val ts = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(Date())
            File(d, "diag.log").appendText("$ts $msg\n")
        } catch (e: Exception) {
        }
    }

    fun readLog(): String {
        return try {
            val f = logFile()
            if (f.exists()) f.readText() else ""
        } catch (e: Exception) {
            ""
        }
    }
}

/** Application entry: installs the log, the foreground tracker and
 *  the uncaught-exception recorder. */
class DiagApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Diag.init(this)
        Diag.log("=== app start (prev abnormal: ${Diag.prevAbnormal}) ===")
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            private var started = 0
            override fun onActivityStarted(a: Activity) {
                started++
                if (started == 1) Diag.setForeground(true)
            }
            override fun onActivityStopped(a: Activity) {
                started--
                if (started <= 0) Diag.setForeground(false)
            }
            override fun onActivityCreated(a: Activity, b: Bundle?) {}
            override fun onActivityResumed(a: Activity) {}
            override fun onActivityPaused(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
            override fun onActivityDestroyed(a: Activity) {}
        })
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            Diag.log("UNCAUGHT in ${t.name}: $e")
            Diag.log(e.stackTraceToString().lineSequence().take(25)
                .joinToString("\n"))
            prev?.uncaughtException(t, e)
        }
    }
}
