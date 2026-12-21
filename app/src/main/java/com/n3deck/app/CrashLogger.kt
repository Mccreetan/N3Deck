package com.n3deck.app

import android.os.Bundle
import android.util.Log
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 把未捕获异常（也就是"闪退"）写进应用私有目录，下次打开 App 时可以直接在首页弹窗里看到，
 * 方便定位问题、也方便把信息反馈给开发者。
 */
object CrashLogger {

    private const val TAG = "N3Deck"
    private const val FILE_NAME = "last_crash.txt"

    fun install(app: android.content.Context) {
        val context = app.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { writeCrash(context, thread, error) }
            if (previous != null) {
                previous.uncaughtException(thread, error)
            } else {
                android.os.Process.killProcess(android.os.Process.myPid())
                kotlin.system.exitProcess(10)
            }
        }
    }

    private fun writeCrash(context: android.content.Context, thread: Thread, error: Throwable) {
        val sw = StringWriter()
        error.printStackTrace(PrintWriter(sw))
        val text = buildString {
            append("时间：")
            append(SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date()))
            append('\n')
            append("机型：")
            append(android.os.Build.MANUFACTURER).append(' ').append(android.os.Build.MODEL)
            append(" / Android ").append(android.os.Build.VERSION.RELEASE)
            append(" (API ").append(android.os.Build.VERSION.SDK_INT).append(")\n")
            append("版本：")
            append(runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull())
            append("\n线程：").append(thread.name).append("\n\n")
            append(sw.toString())
        }
        Log.e(TAG, text)
        File(context.filesDir, FILE_NAME).writeText(text)
    }

    /** 读取上一次记录到的崩溃信息（读取后不会删除，便于反复查看）。 */
    fun readLastCrash(context: android.content.Context): String? {
        val file = File(context.applicationContext.filesDir, FILE_NAME)
        if (!file.exists()) return null
        return runCatching { file.readText() }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    fun clear(context: android.content.Context) {
        runCatching { File(context.applicationContext.filesDir, FILE_NAME).delete() }
    }
}
