package com.nebras.offlinechat

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Direct one-to-one Bluetooth Classic transport.
 * Mesh relaying is not implemented in this prototype.
 */
class BluetoothChatService(
    private val adapter: BluetoothAdapter,
    private val listener: Listener
) {
    interface Listener {
        fun onConnected(deviceName: String)
        fun onMessage(message: String)
        fun onStatus(message: String)
    }

    companion object {
        private val SERVICE_UUID: UUID =
            UUID.fromString("8f3d2a10-6c7b-4e9a-9a21-4d5f7c8b9012")
        private const val SERVICE_NAME = "NebrasOfflineMessenger"
        private const val MAX_MESSAGE_LENGTH = 4096
    }

    private val running = AtomicBoolean(false)
    private val writeLock = Any()
    @Volatile private var serverSocket: android.bluetooth.BluetoothServerSocket? = null
    @Volatile private var activeSocket: BluetoothSocket? = null
    @Volatile private var outputStream: OutputStream? = null

    fun start() {
        if (!running.compareAndSet(false, true)) return
        Thread({
            try {
                serverSocket = adapter.listenUsingRfcommWithServiceRecord(SERVICE_NAME, SERVICE_UUID)
                listener.onStatus("في انتظار اتصال هاتف مقترن...")
                while (running.get()) {
                    val incoming = serverSocket?.accept() ?: break
                    adoptConnection(incoming)
                }
            } catch (error: Exception) {
                if (running.get()) listener.onStatus("تعذر استقبال الاتصال: " + (error.message ?: "خطأ"))
            }
        }, "Nebras-Bluetooth-Server").start()
    }

    fun connect(device: BluetoothDevice) {
        Thread({
            try {
                try { adapter.cancelDiscovery() } catch (_: SecurityException) {}
                val socket = device.createRfcommSocketToServiceRecord(SERVICE_UUID)
                socket.connect()
                adoptConnection(socket)
            } catch (error: Exception) {
                listener.onStatus("فشل الاتصال: " + (error.message ?: "تحقق من اقتران الهاتفين وقربهما"))
            }
        }, "Nebras-Bluetooth-Client").start()
    }

    private fun adoptConnection(socket: BluetoothSocket) {
        synchronized(writeLock) {
            try { activeSocket?.close() } catch (_: Exception) {}
            activeSocket = socket
            outputStream = socket.outputStream
        }
        val name = try { socket.remoteDevice.name ?: "الهاتف الآخر" }
        catch (_: SecurityException) { "الهاتف الآخر" }
        listener.onConnected(name)

        Thread({
            try {
                val reader = BufferedReader(InputStreamReader(socket.inputStream, Charsets.UTF_8))
                while (running.get() && socket.isConnected) {
                    val line = reader.readLine() ?: break
                    if (line.length <= MAX_MESSAGE_LENGTH) listener.onMessage(line)
                }
            } catch (_: Exception) {
                if (running.get()) listener.onStatus("انقطع الاتصال.")
            } finally {
                synchronized(writeLock) {
                    if (activeSocket == socket) {
                        activeSocket = null
                        outputStream = null
                    }
                }
            }
        }, "Nebras-Bluetooth-Reader").start()
    }

    fun send(message: String): Boolean {
        val clean = message.replace("\n", " ").replace("\r", " ").trim()
        if (clean.isEmpty() || clean.length > MAX_MESSAGE_LENGTH) return false
        return try {
            synchronized(writeLock) {
                val stream = outputStream ?: return false
                stream.write((clean + "\n").toByteArray(Charsets.UTF_8))
                stream.flush()
            }
            true
        } catch (_: Exception) {
            listener.onStatus("تعذر إرسال الرسالة. تحقق من الاتصال.")
            false
        }
    }

    fun stop() {
        running.set(false)
        try { serverSocket?.close() } catch (_: Exception) {}
        try { activeSocket?.close() } catch (_: Exception) {}
        synchronized(writeLock) {
            serverSocket = null
            activeSocket = null
            outputStream = null
        }
    }
}
