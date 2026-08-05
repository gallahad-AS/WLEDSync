package com.gallahad.wledsync.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

class WledUdpSender {
    private var socket: DatagramSocket? = null

    fun open() {
        if (socket == null || socket?.isClosed == true) {
            socket = DatagramSocket()
        }
    }

    fun close() {
        socket?.close()
        socket = null
    }

    // Mode A: WLED DRGB protocol — raw per-LED RGB bytes
    suspend fun sendFrame(ip: String, port: Int, colors: IntArray, timeoutSeconds: Int = 2) {
        withContext(Dispatchers.IO) {
            try {
                val s = socket ?: DatagramSocket().also { socket = it }
                val packetData = ByteArray(2 + colors.size)
                packetData[0] = 2 // WLED DRGB protocol identifier
                packetData[1] = timeoutSeconds.toByte()
                for (i in colors.indices) {
                    packetData[2 + i] = colors[i].coerceIn(0, 255).toByte()
                }
                val address = InetAddress.getByName(ip)
                val packet = DatagramPacket(packetData, packetData.size, address, port)
                s.send(packet)
            } catch (e: IOException) {
                e.printStackTrace()
            }
        }
    }

    // Mode B: pre-built WLED-SR "audiosync" packet — send as-is
    suspend fun sendRawBytes(ip: String, port: Int, data: ByteArray) {
        withContext(Dispatchers.IO) {
            try {
                val s = socket ?: DatagramSocket().also { socket = it }
                val address = InetAddress.getByName(ip)
                val packet = DatagramPacket(data, data.size, address, port)
                s.send(packet)
            } catch (e: IOException) {
                e.printStackTrace()
            }
        }
    }
}