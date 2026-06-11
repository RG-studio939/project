package com.example.dron_test

import android.os.Handler
import android.os.Looper

class HoldCommandRepeater(
    private val intervalMs: Long = 150L,
    private val onRepeat: () -> Unit
) {
    private val handler = Handler(Looper.getMainLooper())
    private var running = false

    private val repeatRunnable = object : Runnable {
        override fun run() {
            if (!running) {
                return
            }

            onRepeat()
            handler.postDelayed(this, intervalMs)
        }
    }

    fun start() {
        if (running) {
            return
        }

        running = true
        handler.post(repeatRunnable)
    }

    fun stop() {
        running = false
        handler.removeCallbacks(repeatRunnable)
    }
}