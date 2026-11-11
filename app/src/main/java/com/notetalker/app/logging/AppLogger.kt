package com.notetalker.app.logging

import android.util.Log

object AppLogger {
    fun e(tag: String, message: String, throwable: Throwable? = null) {
        runCatching {
            if (throwable != null) Log.e(tag, message, throwable) else Log.e(tag, message)
        }
    }

    fun w(tag: String, message: String, throwable: Throwable? = null) {
        runCatching {
            if (throwable != null) Log.w(tag, message, throwable) else Log.w(tag, message)
        }
    }

    fun i(tag: String, message: String) {
        runCatching { Log.i(tag, message) }
    }
}
