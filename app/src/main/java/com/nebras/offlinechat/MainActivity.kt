package com.nebras.offlinechat

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity(), BluetoothChatService.Listener {
    private lateinit var bluetoothAdapter: BluetoothAdapter
    private lateinit var chatService: BluetoothChatService
    private lateinit var statusView: TextView
    private lateinit var chatView: TextView
    private lateinit var deviceNames: ArrayAdapter<String>
    private val devices = mutableListOf<BluetoothDevice>()
    private lateinit var historyStore: ChatHistoryStore
    private val chatLog = mutableListOf<String>()

    private val permissions: Array<String>
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
        } else arrayOf(Manifest.permission.BLUETOOTH, Manifest.permission.BLUETOOTH_ADMIN)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val manager = getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        val foundAdapter = manager.adapter
        if (foundAdapter == null) {
            setContentView(TextView(this).apply {
                text = "هذا الهاتف لا يدعم Bluetooth."
                textSize = 20f
                gravity = Gravity.CENTER
            })
            return
        }
        bluetoothAdapter = foundAdapter
        historyStore = ChatHistoryStore(this)
        chatLog.addAll(historyStore.load())
        chatService = BluetoothChatService(bluetoothAdapter, this)
        buildInterface()
        requestBluetoothPermissions()
    }

    private fun buildInterface() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(20, 24, 20, 20)
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        val title = TextView(this).apply {
            text = "نبراس\nتواصل بلا إنترنت"
            textSize = 26f
            gravity = Gravity.CENTER
            setPadding(8, 12, 8, 18)
        }
        statusView = TextView(this).apply {
            text = "بانتظار تفعيل Bluetooth"
            textSize = 15f
            setPadding(4, 8, 4, 8)
        }
        val refreshButton = Button(this).apply {
            text = "تحديث الأجهزة المقترنة"
            setOnClickListener { showPairedDevices() }
        }
        deviceNames = ArrayAdapter(this, android.R.layout.simple_list_item_1, mutableListOf())
        val deviceList = ListView(this).apply {
            adapter = deviceNames
            setOnItemClickListener { _, _, position, _ ->
                devices.getOrNull(position)?.let {
                    statusView.text = "جارٍ الاتصال..."
                    chatService.connect(it)
                }
            }
        }
        chatView = TextView(this).apply {
            text = if (chatLog.isEmpty()) "لا توجد رسائل بعد" else chatLog.joinToString("\n")
            textSize = 16f
            setPadding(8, 12, 8, 12)
        }
        val messageInput = EditText(this).apply {
            hint = "اكتب رسالة نصية"
            textSize = 16f
            maxLines = 3
        }
        val sendButton = Button(this).apply {
            text = "إرسال الرسالة"
            setOnClickListener {
                val message = messageInput.text.toString().trim()
                if (message.isEmpty()) toast("اكتب رسالة أولاً")
                else if (chatService.send(message)) {
                    appendChat("أنا: $message")
                    messageInput.text.clear()
                } else toast("لا يوجد اتصال. اختر هاتفاً مقترناً أولاً.")
            }
        }
        root.addView(title)
        root.addView(statusView)
        root.addView(refreshButton)
        root.addView(deviceList, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 160
        ))
        root.addView(chatView, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ))
        root.addView(Button(this).apply {
            text = "مسح سجل الرسائل"
            setOnClickListener {
                historyStore.clear()
                chatLog.clear()
                chatView.text = "تم مسح سجل الرسائل."
                toast("تم مسح سجل الرسائل من هذا الهاتف.")
            }
        })
        root.addView(messageInput)
        root.addView(sendButton)
        setContentView(root)
    }

    private fun requestBluetoothPermissions() {
        val missing = permissions.filter {
            checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) enableBluetoothAndStart()
        else requestPermissions(missing.toTypedArray(), REQUEST_PERMISSIONS)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String>, grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_PERMISSIONS && grantResults.isNotEmpty() &&
            grantResults.all { it == PackageManager.PERMISSION_GRANTED }) enableBluetoothAndStart()
        else if (requestCode == REQUEST_PERMISSIONS) statusView.text = "يجب السماح بصلاحيات Bluetooth."
    }

    @Suppress("DEPRECATION")
    private fun enableBluetoothAndStart() {
        try {
            if (!bluetoothAdapter.isEnabled) {
                startActivityForResult(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE), REQUEST_ENABLE)
            } else startChatService()
        } catch (_: SecurityException) {
            statusView.text = "تعذر الوصول إلى Bluetooth. راجع الصلاحيات."
        }
    }

    @Deprecated("Compatibility callback")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_ENABLE && resultCode == RESULT_OK) startChatService()
        else if (requestCode == REQUEST_ENABLE) statusView.text = "لم يتم تشغيل Bluetooth."
    }

    private fun startChatService() {
        chatService.start()
        statusView.text = "جاهز. اقترن بالهاتف الآخر من إعدادات Bluetooth."
        showPairedDevices()
    }

    @Suppress("DEPRECATION")
    private fun showPairedDevices() {
        try {
            devices.clear()
            devices.addAll(bluetoothAdapter.bondedDevices.sortedBy {
                try { it.name ?: it.address } catch (_: SecurityException) { it.address }
            })
            deviceNames.clear()
            devices.forEach { device ->
                val name = try { device.name ?: "هاتف غير مسمى" }
                catch (_: SecurityException) { "هاتف" }
                deviceNames.add("$name\n" + device.address)
            }
            deviceNames.notifyDataSetChanged()
            if (devices.isEmpty()) toast("لا توجد أجهزة مقترنة. اقترن بالهاتف الآخر من إعدادات الهاتف.")
        } catch (_: SecurityException) {
            toast("لم تُمنح صلاحية الوصول إلى الأجهزة المقترنة.")
        }
    }

    private fun appendChat(line: String) {
        runOnUiThread {
            chatLog.clear()
            chatLog.addAll(historyStore.append(line))
            chatView.text = chatLog.joinToString("\n")
        }
    }

    override fun onConnected(deviceName: String) {
        runOnUiThread { statusView.text = "متصل بـ $deviceName" }
    }
    override fun onMessage(message: String) = appendChat("الطرف الآخر: $message")
    override fun onStatus(message: String) {
        runOnUiThread { statusView.text = message }
    }

    private fun toast(message: String) =
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    override fun onDestroy() {
        if (::chatService.isInitialized) chatService.stop()
        super.onDestroy()
    }

    companion object {
        private const val REQUEST_PERMISSIONS = 410
        private const val REQUEST_ENABLE = 411
    }
}
