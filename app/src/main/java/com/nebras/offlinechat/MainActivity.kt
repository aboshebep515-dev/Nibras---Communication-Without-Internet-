package com.nebras.offlinechat

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.*
import java.io.File
import java.io.FileOutputStream
 
class MainActivity : Activity(), BluetoothChatService.Listener {
    private lateinit var bluetoothAdapter: BluetoothAdapter
    private lateinit var chatService: BluetoothChatService
    private lateinit var statusView: TextView
    private lateinit var chatView: TextView
    private lateinit var messageInput: EditText
    private lateinit var deviceNames: ArrayAdapter<String>
    private val devices = mutableListOf<BluetoothDevice>()
    private lateinit var historyStore: ChatHistoryStore
    private lateinit var messageStore: MessageActionsStore
    private lateinit var messageActionsBar: HorizontalScrollView
    private lateinit var receivedImagesRow: LinearLayout
    private lateinit var receivedImagesScroll: HorizontalScrollView
    private var selectedMessage: NebrasMessage? = null
    private val chatLog = mutableListOf<String>()
    private var darkMode = true
    private lateinit var rootContainer: LinearLayout

    private val navy = Color.rgb(5, 13, 34)
    private val blue = Color.rgb(10, 35, 76)
    private val gold = Color.rgb(245, 197, 82)
    private val paleGold = Color.rgb(255, 225, 145)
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
        darkMode = getPreferences(Context.MODE_PRIVATE).getBoolean("dark_mode", true)
        historyStore = ChatHistoryStore(this)
        messageStore = MessageActionsStore(this)
        if (messageStore.load().isEmpty()) historyStore.load().forEach { messageStore.add(it) }
        chatLog.addAll(messageStore.load().filterNot { it.hidden }.map { it.text })
        chatService = BluetoothChatService(bluetoothAdapter, this)
        buildInterface()
        loadReceivedImagePreviews()
        if (!darkMode) applyTheme(false)
        requestBluetoothPermissions()
    }

    private fun panel(color: Int, stroke: Int = gold, radius: Float = 18f): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = radius
            setStroke(dp(2), stroke)
        }

    private fun gradientBackground(): GradientDrawable =
        GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(
            Color.rgb(3, 9, 25), Color.rgb(8, 28, 62), Color.rgb(4, 12, 31)
        )).apply { cornerRadius = dp(18).toFloat() }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun styledButton(label: String, filled: Boolean = false): Button =
        Button(this).apply {
            text = label
            textSize = 14f
            isAllCaps = false
            setTextColor(if (filled) navy else paleGold)
            background = if (filled) panel(gold, paleGold, 16f) else panel(blue, gold, 16f)
            minHeight = dp(48)
            setPadding(dp(12), dp(6), dp(12), dp(6))
        }

    private fun buildInterface() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(14), dp(14), dp(14), dp(14))
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            background = gradientBackground()
        }

        rootContainer = root
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        val settingsButton = styledButton("إعدادات التطبيق")
        settingsButton.textSize = 12f
        settingsButton.setOnClickListener { showAppSettings() }
        val menuButton = styledButton("☰\n▼")
        menuButton.textSize = 17f
        menuButton.setOnClickListener { showMainMenu(it) }
        topBar.addView(settingsButton, LinearLayout.LayoutParams(0, dp(48), 1f))
        topBar.addView(Space(this), LinearLayout.LayoutParams(dp(12), 1))
        topBar.addView(menuButton, LinearLayout.LayoutParams(dp(64), dp(48)))
        
        val title = TextView(this).apply {
            text = "نــبــراس"
            textSize = 30f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(paleGold)
            setShadowLayer(12f, 0f, 0f, gold)
            setPadding(0, dp(12), 0, 0)
        }
        val subtitle = TextView(this).apply {
            text = "تواصل بلا إنترنت"
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(196, 213, 239))
            setPadding(0, 0, 0, dp(10))
        }
        statusView = TextView(this).apply {
            text = "بانتظار تفعيل Bluetooth"
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(paleGold)
            setPadding(dp(8), dp(5), dp(8), dp(8))
        }
        chatView = TextView(this).apply {
            text = if (chatLog.isEmpty()) "ابدأ محادثتك مع جهاز مقترن" else chatLog.joinToString("\n\n")
            textSize = 16f
            gravity = Gravity.TOP or Gravity.RIGHT
            setTextColor(Color.WHITE)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = panel(Color.rgb(7, 20, 45), gold, 20f)
            setOnClickListener { showPreviousMessages() }
        }
        val chatParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ).apply { topMargin = dp(4); bottomMargin = dp(12) }

        messageInput = EditText(this).apply {
            hint = "اكتب رسالتك..."
            textSize = 18f
            gravity = Gravity.TOP or Gravity.RIGHT
            minLines = 3
            maxLines = 5
            setTextColor(Color.WHITE)
            setHintTextColor(Color.rgb(177, 190, 211))
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = panel(Color.rgb(6, 17, 39), gold, 20f)
        }
        messageActionsBar = buildMessageActionBar().apply { visibility = View.GONE }
        receivedImagesRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        receivedImagesScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = true
            visibility = View.GONE
            background = panel(Color.rgb(7, 20, 45), gold, 14f)
            addView(receivedImagesRow, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.MATCH_PARENT
            ))
        }
        val inputParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(116)
        ).apply { bottomMargin = dp(10) }

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        val imageButton = styledButton("إرسال صورة")
        imageButton.setOnClickListener { chooseImage() }
        val sendButton = styledButton("إرسال  ➤", true)
        sendButton.setOnClickListener { sendCurrentMessage() }
        actions.addView(imageButton, LinearLayout.LayoutParams(0, dp(50), 1f))
        actions.addView(Space(this), LinearLayout.LayoutParams(dp(10), 1))
        actions.addView(sendButton, LinearLayout.LayoutParams(0, dp(50), 1f))

        root.addView(topBar)
        root.addView(title)
        root.addView(subtitle)
        root.addView(statusView)
        root.addView(chatView, chatParams)
        root.addView(receivedImagesScroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(104)).apply { bottomMargin = dp(6) })
        root.addView(messageActionsBar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(54)))
        root.addView(messageInput, inputParams)
        root.addView(actions)
        setContentView(root)
    }

    private fun applyTheme(useDark: Boolean) {
        darkMode = useDark
        getPreferences(Context.MODE_PRIVATE).edit().putBoolean("dark_mode", useDark).apply()
        if (!::rootContainer.isInitialized) return
        if (useDark) {
            rootContainer.background = gradientBackground()
            chatView.setTextColor(Color.WHITE)
            chatView.background = panel(Color.rgb(7, 20, 45), gold, 20f)
            messageInput.setTextColor(Color.WHITE)
            messageInput.setHintTextColor(Color.rgb(177, 190, 211))
            messageInput.background = panel(Color.rgb(6, 17, 39), gold, 20f)
            statusView.setTextColor(paleGold)
        } else {
            rootContainer.background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(225, 237, 250), Color.rgb(244, 247, 252))
            )
            chatView.setTextColor(Color.rgb(18, 34, 58))
            chatView.background = panel(Color.WHITE, gold, 20f)
            messageInput.setTextColor(Color.rgb(18, 34, 58))
            messageInput.setHintTextColor(Color.GRAY)
            messageInput.background = panel(Color.WHITE, gold, 20f)
            statusView.setTextColor(Color.rgb(18, 34, 58))
        }
        toast(if (useDark) "تم تفعيل الوضع الليلي" else "تم تفعيل الوضع النهاري")
    }

    private fun showMainMenu(anchor: View) {
        val popup = PopupMenu(this, anchor)
        popup.menu.add("الأجهزة المقترنة").setOnMenuItemClickListener { showPairedDevices(); true }
        popup.menu.add("المحادثات السابقة").setOnMenuItemClickListener { showPreviousMessages(); true }
        popup.menu.add("الرسائل المخفية").setOnMenuItemClickListener { showHiddenMessages(); true }
        popup.menu.add("حفظ كمسودة").setOnMenuItemClickListener { saveDraft(); true }
        popup.menu.add("المفضلة والمثبتة").setOnMenuItemClickListener { showFavorites(); true }
        popup.menu.add("نقل للأعلى").setOnMenuItemClickListener { moveSelectedToTop(); true }
        popup.menu.add("إخفاء من الرسائل").setOnMenuItemClickListener { hideSelectedMessage(); true }
        popup.menu.add("الحذف المجدول").setOnMenuItemClickListener { scheduleSelectedDelete(); true }
        popup.menu.add("حذف نهائي").setOnMenuItemClickListener { deleteSelectedMessage(); true }
        popup.menu.add("مسح كل السجل").setOnMenuItemClickListener { confirmClearHistory(); true }
        popup.menu.add("معلومات الاتصال").setOnMenuItemClickListener { showConnectionInfo(); true }
        popup.show()
    }

    private fun showAppSettings() {
        val options = arrayOf("الوضع الليلي", "الوضع النهاري", "الإشعارات", "استرجاع المسودة")
        AlertDialog.Builder(this)
            .setTitle("إعدادات التطبيق")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> applyTheme(true)
                    1 -> applyTheme(false)
                    2 -> toast("إعداد الإشعارات سيضاف لاحقًا")
                    3 -> restoreDraft()
                }
            }.setNegativeButton("إغلاق", null).show()
    }

    private fun buildMessageActionBar(): HorizontalScrollView {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            setPadding(dp(4), dp(2), dp(4), dp(2))
            background = panel(blue, gold, 14f)
        }
        val actions = listOf(
            "مسودة" to { saveSelectedAsDraft() },
            "استعادة" to { restoreSelectedMessage() },
            "مفضلة" to { toggleSelectedFavorite() },
            "للأعلى" to { moveSelectedToTop() },
            "إخفاء" to { hideSelectedMessage() },
            "حذف مجدول" to { scheduleSelectedDelete() },
            "حذف نهائي" to { deleteSelectedMessage() }
        )
        actions.forEach { (label, action) ->
            val button = styledButton(label)
            button.textSize = 10f
            bar.addView(button, LinearLayout.LayoutParams(
                dp(if (label == "حذف مجدول") 94 else 76), dp(44)
            ).apply { marginStart = dp(2); marginEnd = dp(2) })
            button.setOnClickListener { action() }
        }
        return HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(bar, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            ))
        }
    }

    private fun refreshChatDisplay() {
        val items = messageStore.load().filterNot { it.hidden }
            .sortedWith(compareByDescending<NebrasMessage> { it.pinned }.thenBy { it.createdAt })
        chatLog.clear()
        chatLog.addAll(items.map { it.text })
        chatView.text = if (items.isEmpty()) "ابدأ محادثتك مع جهاز مقترن"
            else items.joinToString("\n\n") { (if (it.favorite) "★ " else "") + it.text }
    }

    private fun showFavorites() {
        val items = messageStore.load().filter { it.favorite || it.pinned }
        if (items.isEmpty()) { toast("لا توجد رسائل مفضلة أو مثبتة"); return }
        AlertDialog.Builder(this).setTitle("المفضلة والمثبتة")
            .setItems(items.map { it.text }.toTypedArray()) { _, index ->
                selectedMessage = items[index]
                chatView.text = selectedMessage?.text
                messageActionsBar.visibility = View.VISIBLE
            }.setNegativeButton("إغلاق", null).show()
    }

    private fun showPreviousMessages() {
        val items = messageStore.load().filterNot { it.hidden }
            .sortedWith(compareByDescending<NebrasMessage> { it.pinned }.thenByDescending { it.createdAt })
        if (items.isEmpty()) { toast("لا توجد رسائل محفوظة"); return }
        AlertDialog.Builder(this).setTitle("المحادثات السابقة")
            .setItems(items.map { it.text }.toTypedArray()) { _, index ->
                selectedMessage = items[index]
                chatView.text = selectedMessage?.text
                messageActionsBar.visibility = View.VISIBLE
            }.setNegativeButton("إغلاق", null).show()
    }

    private fun showHiddenMessages() {
        val items = messageStore.load().filter { it.hidden }
        if (items.isEmpty()) { toast("لا توجد رسائل مخفية"); return }
        AlertDialog.Builder(this).setTitle("الرسائل المخفية")
            .setItems(items.map { it.text }.toTypedArray()) { _, index ->
                selectedMessage = items[index]
                chatView.text = selectedMessage?.text
                messageActionsBar.visibility = View.VISIBLE
            }.setNegativeButton("إغلاق", null).show()
    }

    private fun restoreSelectedMessage() {
        val item = selectedMessage ?: run { toast("اختر رسالة مخفية أولاً"); return }
        messageStore.update(item.id) { it.copy(hidden = false) }
        selectedMessage = null
        messageActionsBar.visibility = View.GONE
        refreshChatDisplay()
        toast("تمت استعادة الرسالة")
    }

    private fun saveSelectedAsDraft() {
        val item = selectedMessage
        val draft = item?.text ?: messageInput.text.toString().trim()
        if (draft.isBlank()) { toast("لا توجد رسالة لحفظها"); return }
        getPreferences(Context.MODE_PRIVATE).edit().putString("message_draft", draft).apply()
        toast("تم حفظ المسودة على الهاتف")
    }

    private fun restoreDraft() {
        val draft = getPreferences(Context.MODE_PRIVATE).getString("message_draft", null)
        if (draft.isNullOrBlank()) toast("لا توجد مسودة محفوظة")
        else { messageInput.setText(draft); messageInput.setSelection(draft.length) }
    }

    private fun toggleSelectedFavorite() {
        val item = selectedMessage ?: run { toast("افتح رسالة أولاً"); return }
        messageStore.update(item.id) { it.copy(favorite = !it.favorite) }
        selectedMessage = messageStore.load().find { it.id == item.id }
        toast(if (selectedMessage?.favorite == true) "أضيفت للمفضلة" else "أزيلت من المفضلة")
        refreshChatDisplay()
    }

    private fun moveSelectedToTop() {
        val item = selectedMessage ?: run { toast("افتح رسالة من المحادثات أولاً"); return }
        messageStore.update(item.id) { it.copy(pinned = true) }
        selectedMessage = messageStore.load().find { it.id == item.id }
        refreshChatDisplay()
        toast("تم تثبيت الرسالة أعلى القائمة")
    }

    private fun hideSelectedMessage() {
        val item = selectedMessage ?: run { toast("افتح رسالة أولاً"); return }
        messageStore.update(item.id) { it.copy(hidden = true) }
        selectedMessage = null
        messageActionsBar.visibility = View.GONE
        refreshChatDisplay()
        toast("أخفيت الرسالة من القائمة")
    }

    private fun scheduleSelectedDelete() {
        val item = selectedMessage ?: run { toast("افتح رسالة أولاً"); return }
        val choices = arrayOf("بعد ساعة", "بعد 24 ساعة", "بعد 7 أيام")
        val delays = longArrayOf(3600000L, 86400000L, 604800000L)
        AlertDialog.Builder(this).setTitle("جدولة حذف الرسالة")
            .setItems(choices) { _, which ->
                messageStore.update(item.id) { it.copy(deleteAt = System.currentTimeMillis() + delays[which]) }
                selectedMessage = null
                messageActionsBar.visibility = View.GONE
                toast("ستُحذف بعد الموعد عند فتح التطبيق")
            }.setNegativeButton("إلغاء", null).show()
    }

    private fun deleteSelectedMessage() {
        val item = selectedMessage ?: run { toast("افتح رسالة أولاً"); return }
        AlertDialog.Builder(this).setTitle("حذف الرسالة نهائيًا؟")
            .setMessage("لن يمكن استرجاعها من هذا الهاتف.")
            .setNegativeButton("إلغاء", null)
            .setPositiveButton("حذف") { _, _ ->
                messageStore.delete(item.id)
                selectedMessage = null
                messageActionsBar.visibility = View.GONE
                refreshChatDisplay()
                toast("تم حذف الرسالة")
            }.show()
    }

    private fun saveDraft() {
        val draft = messageInput.text.toString().trim()
        if (draft.isEmpty()) toast("اكتب الرسالة أولاً لحفظها كمسودة")
        else {
            getPreferences(Context.MODE_PRIVATE).edit().putString("message_draft", draft).apply()
            toast("تم حفظ المسودة على هذا الهاتف")
        }
    }

    private fun confirmClearHistory() {
        AlertDialog.Builder(this).setTitle("حذف سجل الرسائل نهائيًا؟")
            .setMessage("سيُحذف السجل المحفوظ على هذا الهاتف.")
            .setNegativeButton("إلغاء", null)
            .setPositiveButton("حذف") { _, _ ->
                historyStore.clear()
                messageStore.clear()
                chatLog.clear()
                selectedMessage = null
                messageActionsBar.visibility = View.GONE
                chatView.text = "لا توجد رسائل بعد"
                toast("تم حذف سجل الرسائل")
            }.show()
    }

    private fun showConnectionInfo() {
        AlertDialog.Builder(this).setTitle("الاتصال")
            .setMessage("نبراس يستخدم اتصال Bluetooth مباشرًا بين هاتفين مقترنين وقريبين. لا يحتاج إلى إنترنت، لكنه ليس شبكة بعيدة أو Mesh.")
            .setPositiveButton("حسنًا", null).show()
    }

    private fun chooseImage() {
        val intent = Intent(Intent.ACTION_GET_CONTENT).apply { type = "image/*" }
        try {
            startActivityForResult(Intent.createChooser(intent, "اختر صورة"), REQUEST_IMAGE)
        } catch (_: Exception) {
            toast("تعذر فتح معرض الصور")
        }
    }

    @Deprecated("Compatibility callback")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_IMAGE && resultCode == RESULT_OK && data?.data != null) {
            sendSelectedImage(data.data!!)
        } else if (requestCode == REQUEST_ENABLE && resultCode == RESULT_OK) startChatService()
        else if (requestCode == REQUEST_ENABLE) statusView.text = "لم يتم تشغيل Bluetooth."
    }

    private fun sendSelectedImage(uri: android.net.Uri) {
        Thread({
            try {
                val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: throw IllegalStateException("تعذر قراءة الصورة")
                if (bytes.isEmpty() || bytes.size > 5 * 1024 * 1024) {
                    runOnUiThread { toast("اختر صورة لا يتجاوز حجمها 5 ميجابايت") }
                    return@Thread
                }
                val name = uri.lastPathSegment?.substringAfterLast('/')?.take(80) ?: "image.jpg"
                val sent = chatService.sendImage(name, bytes)
                runOnUiThread {
                    if (sent) appendChat("📷 أرسلت صورة: $name")
                    else toast("لا يوجد اتصال Bluetooth لإرسال الصورة")
                }
            } catch (error: Exception) {
                runOnUiThread { toast("تعذر إرسال الصورة: ${error.message ?: "خطأ"}") }
            }
        }, "Nebras-Image-Sender").start()
    }

    override fun onImage(fileName: String, bytes: ByteArray) {
        Thread({
            try {
                val folder = File(filesDir, "received-images").apply { mkdirs() }
                val safeName = fileName.replace(Regex("[^A-Za-z0-9._-]"), "_").take(60)
                val output = File(folder, "${System.currentTimeMillis()}-$safeName")
                FileOutputStream(output).use { it.write(bytes) }
                runOnUiThread {
                    addReceivedImagePreview(output)
                    appendChat("📷 صورة مستلمة: $safeName")
                    toast("وصلت صورة وحُفظت وعُرضت داخل المحادثة")
                }
            } catch (_: Exception) {
                runOnUiThread { toast("وصلت صورة لكن تعذر حفظها") }
            }
        }, "Nebras-Image-Saver").start()
    }

    private fun loadReceivedImagePreviews() {
        val folder = File(filesDir, "received-images")
        if (!folder.exists()) return
        folder.listFiles()?.filter { it.isFile && it.length() > 0L }
            ?.sortedBy { it.lastModified() }
            ?.forEach { addReceivedImagePreview(it) }
    }

    private fun addReceivedImagePreview(file: File) {
        if (!::receivedImagesRow.isInitialized || !file.exists()) return
        val bitmap = BitmapFactory.decodeFile(file.absolutePath) ?: return
        val preview = ImageView(this).apply {
            setImageBitmap(bitmap)
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = panel(Color.rgb(7, 20, 45), gold, 12f)
            contentDescription = "صورة مستلمة: ${file.name}"
            setPadding(dp(2), dp(2), dp(2), dp(2))
            setOnClickListener {
                val fullImage = ImageView(this@MainActivity).apply {
                    setImageBitmap(BitmapFactory.decodeFile(file.absolutePath))
                    adjustViewBounds = true
                    scaleType = ImageView.ScaleType.FIT_CENTER
                }
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("عرض الصورة")
                    .setView(ScrollView(this@MainActivity).apply { addView(fullImage) })
                    .setPositiveButton("إغلاق", null)
                    .show()
            }
        }
        receivedImagesRow.addView(preview, LinearLayout.LayoutParams(dp(96), dp(88)).apply {
            marginStart = dp(4)
            marginEnd = dp(4)
        })
        receivedImagesScroll.visibility = View.VISIBLE
    }

    private fun sendCurrentMessage() {
        val message = messageInput.text.toString().trim()
        if (message.isEmpty()) toast("اكتب رسالة أولاً")
        else if (chatService.send(message)) {
            appendChat("أنا: $message")
            messageInput.text.clear()
        } else toast("لا يوجد اتصال. اختر هاتفاً مقترناً أولاً.")
    }

    private fun requestBluetoothPermissions() {
        val missing = permissions.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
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
            val names = devices.map { device ->
                val name = try { device.name ?: "هاتف غير مسمى" } catch (_: SecurityException) { "هاتف" }
                "$name\n${device.address}"
            }.toTypedArray()
            AlertDialog.Builder(this).setTitle("الأجهزة المقترنة")
                .setItems(names) { _, position ->
                    devices.getOrNull(position)?.let {
                        statusView.text = "جارٍ الاتصال..."
                        chatService.connect(it)
                    }
                }.setNegativeButton("إغلاق", null).show()
            if (devices.isEmpty()) toast("لا توجد أجهزة مقترنة. اقترن بالهاتف الآخر من إعدادات الهاتف.")
        } catch (_: SecurityException) {
            toast("لم تُمنح صلاحية الوصول إلى الأجهزة المقترنة.")
        }
    }

    private fun appendChat(line: String) {
        runOnUiThread {
            historyStore.append(line)
            messageStore.add(line)
            refreshChatDisplay()
        }
    }

    override fun onConnected(deviceName: String) {
        runOnUiThread { statusView.text = "متصل بـ $deviceName" }
    }
    override fun onMessage(message: String) = appendChat("الطرف الآخر: $message")
    override fun onStatus(message: String) {
        runOnUiThread { statusView.text = message }
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    override fun onDestroy() {
        if (::chatService.isInitialized) chatService.stop()
        super.onDestroy()
    }

    companion object {
        private const val REQUEST_PERMISSIONS = 410
        private const val REQUEST_ENABLE = 411
        private const val REQUEST_IMAGE = 412
    }
}
