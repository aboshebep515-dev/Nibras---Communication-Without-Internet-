package com.nebras.offlinechat

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import java.io.DataInputStream
import java.io.DataOutputStream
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
        fun onImage(fileName: String, bytes: ByteArray)
        fun onStatus(message: String)
    }

    companion object {
        private val SERVICE_UUID: UUID =
            UUID.fromString("8f3d2a10-6c7b-4e9a-9a21-4d5f7c8b9012")
        private const val SERVICE_NAME = "NebrasOfflineMessenger"
        private const val MAX_MESSAGE_LENGTH = 4096
        private const val MAX_IMAGE_BYTES = 5 * 1024 * 1024
        private const val MAX_FILE_NAME_BYTES = 255
    }

    private val running = AtomicBoolean(false)
    private val writeLock = Any()
    @Volatile private var serverSocket: android.bluetooth.BluetoothServerSocket? = null
    @Volatile private var activeSocket: BluetoothSocket? = null
    @Volatile private var outputStream: DataOutputStream? = null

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
            outputStream = DataOutputStream(socket.outputStream)
        }
        val name = try { socket.remoteDevice.name ?: "الهاتف الآخر" }
        catch (_: SecurityException) { "الهاتف الآخر" }
        listener.onConnected(name)

        Thread({
            try {
                val input = DataInputStream(socket.inputStream)
                while (running.get() && socket.isConnected) {
                    when (input.readUnsignedByte().toChar()) {
                        'T' -> {
                            val length = input.readInt()
                            if (length in 1..MAX_MESSAGE_LENGTH) {
                                val bytes = ByteArray(length)
                                input.readFully(bytes)
                                listener.onMessage(String(bytes, Charsets.UTF_8))
                            } else throw IllegalStateException("حجم رسالة غير صالح")
                        }
                        'I' -> {
                            val nameLength = input.readInt()
                            if (nameLength !in 1..MAX_FILE_NAME_BYTES) throw IllegalStateException("اسم ملف غير صالح")
                            val nameBytes = ByteArray(nameLength)
                            input.readFully(nameBytes)
                            val imageLength = input.readInt()
                            if (imageLength !in 1..MAX_IMAGE_BYTES) throw IllegalStateException("حجم صورة غير مسموح")
                            val imageBytes = ByteArray(imageLength)
                            input.readFully(imageBytes)
                            listener.onImage(String(nameBytes, Charsets.UTF_8), imageBytes)
                        }
                        else -> throw IllegalStateException("نوع بيانات غير معروف")
                    }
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
                val bytes = clean.toByteArray(Charsets.UTF_8)
                stream.writeByte('T'.code)
                stream.writeInt(bytes.size)
                stream.write(bytes)
                stream.flush()
            }
            true
        } catch (_: Exception) {
            listener.onStatus("تعذر إرسال الرسالة. تحقق من الاتصال.")
            false
        }
    }

    fun sendImage(fileName: String, bytes: ByteArray): Boolean {
        if (bytes.isEmpty() || bytes.size > MAX_IMAGE_BYTES) return false
        val safeName = fileName.substringAfterLast('/').take(80).ifBlank { "image.jpg" }
        val nameBytes = safeName.toByteArray(Charsets.UTF_8)
        return try {
            synchronized(writeLock) {
                val stream = outputStream ?: return false
                stream.writeByte('I'.code)
                stream.writeInt(nameBytes.size)
                stream.write(nameBytes)
                stream.writeInt(bytes.size)
                stream.write(bytes)
                stream.flush()
            }
            true
        } catch (_: Exception) {
            listener.onStatus("تعذر إرسال الصورة. تحقق من الاتصال.")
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
