package com.example.dron_test

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.widget.ImageView
import java.io.BufferedInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean

class MjpegReceiver(
    private val mjpegUrl: String,
    private val imageView: ImageView,
    private val statusCallback: (String) -> Unit,
    private val frameCallback: ((Bitmap) -> Unit)? = null
) {
    private val running = AtomicBoolean(false)
    private var workerThread: Thread? = null

    fun start() {
        if (running.get()) {
            return
        }

        running.set(true)

        workerThread = Thread {
            runLoop()
        }

        workerThread?.start()
    }

    fun stop() {
        running.set(false)

        try {
            workerThread?.interrupt()
        } catch (_: Exception) {
        }

        workerThread = null
    }

    private fun runLoop() {
        while (running.get()) {
            var connection: HttpURLConnection? = null

            try {
                statusCallback("MJPEG connecting...\n$mjpegUrl")

                val url = URL(mjpegUrl)
                connection = url.openConnection() as HttpURLConnection
                connection.connectTimeout = 3000
                connection.readTimeout = 3000
                connection.useCaches = false
                connection.doInput = true
                connection.connect()

                statusCallback("MJPEG connected\n$mjpegUrl")

                val input = BufferedInputStream(connection.inputStream)
                val buffer = ByteArray(4096)
                val frameBuffer = ArrayList<Byte>(128 * 1024)

                while (running.get()) {
                    val len = input.read(buffer)

                    if (len <= 0) {
                        break
                    }

                    for (i in 0 until len) {
                        frameBuffer.add(buffer[i])
                    }

                    while (true) {
                        val start = findMarker(frameBuffer, 0xFF.toByte(), 0xD8.toByte())
                        val end = findMarker(frameBuffer, 0xFF.toByte(), 0xD9.toByte())

                        if (start >= 0 && end > start) {
                            val jpgBytes = ByteArray(end - start + 2)

                            for (i in jpgBytes.indices) {
                                jpgBytes[i] = frameBuffer[start + i]
                            }

                            val removeCount = end + 2
                            repeat(removeCount) {
                                if (frameBuffer.isNotEmpty()) {
                                    frameBuffer.removeAt(0)
                                }
                            }

                            val bitmap = BitmapFactory.decodeByteArray(
                                jpgBytes,
                                0,
                                jpgBytes.size
                            )

                            if (bitmap != null) {
                                frameCallback?.invoke(bitmap)

                                imageView.post {
                                    imageView.setImageBitmap(bitmap)
                                }
                            }
                        } else {
                            if (frameBuffer.size > 512 * 1024) {
                                frameBuffer.clear()
                            }

                            break
                        }
                    }
                }

                input.close()

            } catch (e: Exception) {
                statusCallback("MJPEG error\n${e.message}")
                sleepSafe(1000)
            } finally {
                try {
                    connection?.disconnect()
                } catch (_: Exception) {
                }
            }
        }

        statusCallback("MJPEG stopped")
    }

    private fun findMarker(data: ArrayList<Byte>, b1: Byte, b2: Byte): Int {
        for (i in 0 until data.size - 1) {
            if (data[i] == b1 && data[i + 1] == b2) {
                return i
            }
        }

        return -1
    }

    private fun sleepSafe(ms: Long) {
        try {
            Thread.sleep(ms)
        } catch (_: InterruptedException) {
        }
    }
}