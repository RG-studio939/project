package com.example.dron_test

import android.os.Handler
import android.os.Looper
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

class UdpUpLink(
    private val targetIp: String,
    private val targetPort: Int
) {
    private val mainHandler = Handler(Looper.getMainLooper())

    fun send(
        command: String,
        callback: (String) -> Unit
    ) {
        Thread {
            try {
                val socket = DatagramSocket()
                socket.broadcast = false

                val address = InetAddress.getByName(targetIp)
                val data = command.toByteArray(Charsets.UTF_8)

                val packet = DatagramPacket(
                    data,
                    data.size,
                    address,
                    targetPort
                )

                socket.send(packet)
                socket.close()

                mainHandler.post {
                    callback(
                        "UDP SENT\n" +
                                "CMD=$command\n" +
                                "TO=$targetIp:$targetPort"
                    )
                }

            } catch (e: Exception) {
                mainHandler.post {
                    callback(
                        "UDP SEND ERROR\n" +
                                "CMD=$command\n" +
                                "TO=$targetIp:$targetPort\n" +
                                "ERR=${e.message}"
                    )
                }
            }
        }.start()
    }
}