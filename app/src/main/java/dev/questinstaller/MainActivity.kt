package dev.questinstaller

import android.app.Activity
import android.app.AlertDialog
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowInsets
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.UUID
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private lateinit var usb: UsbManager
    private lateinit var apkLabel: TextView
    private lateinit var deviceLabel: TextView
    private lateinit var status: TextView
    private lateinit var pick: Button
    private lateinit var connect: Button
    private lateinit var check: Button
    private lateinit var install: Button
    private lateinit var cancel: Button
    private val worker = Executors.newSingleThreadExecutor()
    private val permissionAction = "dev.questinstaller.USB_PERMISSION." + UUID.randomUUID()
    private var apk: SelectedApk? = null
    private var selected: QuestPort? = null
    private var pending: QuestPort? = null
    private var operation: QuestConnection? = null
    private var stopping = false
    private var readingSelection = false

    private val usbEvents = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                permissionAction -> {
                    val port = pending ?: return
                    pending = null
                    if (isConnected(port) && usb.hasPermission(port.device)) {
                        selected = port
                        show("USB permission granted. Check the connection to verify headset authorization.")
                    } else {
                        show("USB access was denied or the Quest was disconnected. Select the Quest and retry.")
                    }
                }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    @Suppress("DEPRECATION")
                    val device = intent.getParcelableExtra<UsbDevice>(UsbManager.EXTRA_DEVICE)
                    val port = selected ?: pending
                    if (port != null && (device == port.device || !isConnected(port))) {
                        selected = null
                        pending = null
                        if (operation != null) {
                            stop("Quest disconnected. Reconnect and select it again. If you started an install, check Unknown Sources before retrying.")
                        } else show("Quest disconnected. Reconnect the USB cable and select the headset again.")
                    }
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        usb = getSystemService(UsbManager::class.java)
        val padding = (24 * resources.displayMetrics.density).toInt()
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding, padding, padding)
        }
        val scroll = ScrollView(this).apply { addView(column) }
        scroll.setOnApplyWindowInsetsListener { view, insets ->
            @Suppress("DEPRECATION")
            if (Build.VERSION.SDK_INT >= 30) {
                val safe = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                view.setPadding(safe.left, safe.top, safe.right, safe.bottom)
            } else {
                view.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            }
            insets
        }
        setContentView(scroll)

        fun label(value: String, size: Float = 16f) = TextView(this).apply {
            text = value
            textSize = size
            setPadding(0, padding / 3, 0, padding / 3)
            column.addView(this)
        }
        fun button(value: String, action: () -> Unit) = Button(this).apply {
            text = value
            isAllCaps = false
            setOnClickListener { action() }
            column.addView(this)
        }
        label(getString(R.string.app_name), 28f)
        apkLabel = label("")
        pick = button("Choose APK") { openPicker() }
        deviceLabel = label("")
        connect = button("Select Quest") { selectQuest() }
        check = button("Check connection") {
            selected?.let { port ->
                startOperation(port) { connection, update -> connection.check(update) }
            }
        }
        install = button("Review install") { confirm() }
        cancel = button("Cancel") {
            stop("Canceled. Check Unknown Sources before retrying if installation had started.")
        }
        status = label("")
        status.accessibilityLiveRegion = android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE

        val filter = IntentFilter(permissionAction).apply {
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(usbEvents, filter, RECEIVER_NOT_EXPORTED)
        else @Suppress("DEPRECATION") registerReceiver(usbEvents, filter)
        show("Connect a Quest in Developer Mode with a USB data cable.")
        if (savedInstanceState == null) readSharedApk(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        readSharedApk(intent)
    }

    private fun readSharedApk(intent: Intent) {
        if (intent.action != Intent.ACTION_SEND && intent.action != Intent.ACTION_SEND_MULTIPLE) return
        if (operation != null || readingSelection) {
            show("Finish the current operation, then share the APK again.")
            return
        }
        @Suppress("DEPRECATION")
        val uri = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            intent.getParcelableExtra<android.os.Parcelable>(Intent.EXTRA_STREAM) as? Uri
        }
        if (intent.action != Intent.ACTION_SEND || uri == null ||
            (intent.clipData?.itemCount ?: 0) > 1 || uri.scheme != "content") {
            show("Share one standalone APK from Files.")
            return
        }
        selectApk(uri)
    }

    private fun show(message: String) {
        status.text = message
        refresh()
    }

    private fun refresh() {
        apkLabel.text = apk?.description ?: "No APK selected"
        deviceLabel.text = when {
            pending != null -> "Waiting for phone USB permission"
            selected != null -> "Selected headset: ${name(selected!!)}"
            else -> "No headset selected"
        }
        val idle = operation == null && pending == null && !readingSelection
        pick.isEnabled = idle
        connect.isEnabled = idle
        check.isEnabled = idle && selected != null
        install.isEnabled = idle && apk != null && selected != null
        cancel.isEnabled = operation != null && !stopping
    }

    @Suppress("DEPRECATION")
    private fun openPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            putExtra(Intent.EXTRA_LOCAL_ONLY, true)
            // Some local file providers label APKs as generic binary documents.
            type = "*/*"
        }
        try {
            startActivityForResult(intent, 1)
        } catch (_: android.content.ActivityNotFoundException) {
            show("The system file picker is unavailable on this phone.")
        }
    }

    @Deprecated("Uses the platform document picker result")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 1 || resultCode != RESULT_OK) return
        data?.data?.let(::selectApk)
    }

    private fun selectApk(uri: Uri) {
        if (operation != null || readingSelection) {
            show("Finish the current operation, then select the APK again.")
            return
        }
        apk?.close()
        apk = null
        readingSelection = true
        show("Reading selected APK…")
        worker.execute {
            val result = runCatching { SelectedApk.read(applicationContext, uri) }
            runOnUiThread {
                if (isDestroyed) {
                    result.getOrNull()?.close()
                    return@runOnUiThread
                }
                readingSelection = false
                apk = result.getOrNull()
                show(result.fold(
                    onSuccess = { "APK ready for review." },
                    onFailure = {
                        (it as? ApkSelectionException)?.message
                            ?: "Could not read the APK. Save it locally and check available phone storage."
                    },
                ))
            }
        }
    }

    private fun name(port: QuestPort): String {
        val product = port.device.productName ?: "Meta Quest"
        val quests = usb.deviceList.values.count { QuestPort.find(it) != null }
        return if (quests > 1) "$product (USB device ${port.device.deviceId})" else product
    }

    private fun isConnected(port: QuestPort): Boolean =
        usb.deviceList[port.device.deviceName] == port.device

    private fun selectQuest() {
        val ports = usb.deviceList.values.mapNotNull(QuestPort::find)
        when (ports.size) {
            0 -> {
                selected = null
                val message = when {
                    !packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_USB_HOST) ->
                        "This phone does not report USB host support."
                    usb.deviceList.values.any { it.vendorId == QuestPort.META_VENDOR_ID } ->
                        "Quest detected without a debugging interface. Enable Developer Mode, wake the headset, then reconnect."
                    else -> "No Quest detected. Use a USB data cable and check that the phone is the USB host."
                }
                show(message)
            }
            1 -> requestAccess(ports.single())
            else -> AlertDialog.Builder(this).setTitle("Select Quest")
                .setItems(ports.map(::name).toTypedArray()) { _, index ->
                    requestAccess(ports[index])
                }
                .setNegativeButton("Cancel", null).show()
        }
    }

    private fun requestAccess(port: QuestPort) {
        selected = null
        if (!isConnected(port)) {
            show("Quest disconnected. Reconnect and select it again.")
            return
        }
        if (usb.hasPermission(port.device)) {
            selected = port
            show("USB access granted.")
            return
        }
        pending = port
        show("Approve USB access on the phone.")
        val reply = PendingIntent.getBroadcast(this, 0,
            Intent(permissionAction).setPackage(packageName),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT)
        try {
            usb.requestPermission(port.device, reply)
        } catch (_: RuntimeException) {
            pending = null
            show("Could not request USB access. Reconnect the Quest and retry.")
        }
    }

    private fun confirm() {
        val port = selected ?: return
        val file = apk ?: return
        AlertDialog.Builder(this).setTitle("Install APK?")
            .setMessage("${file.description}\n\nHeadset: ${name(port)}\n\nA compatible version may replace the installed app.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Install") { _, _ ->
                if (apk !== file || operation != null || readingSelection) {
                    show("Review the current APK before installing.")
                } else if (selected === port && isConnected(port) && usb.hasPermission(port.device)) {
                    startOperation(port) { connection, update ->
                        QuestInstall(connection, file).run(update)
                    }
                } else {
                    selected = null
                    show("Quest USB access was lost. Select the headset again.")
                }
            }.show()
    }

    private fun startOperation(
        port: QuestPort,
        run: (QuestConnection, (String) -> Unit) -> String,
    ) {
        val task = QuestConnection(usb, port)
        operation = task
        show("Starting…")
        worker.execute {
            val message = try {
                run(task) { update ->
                    runOnUiThread { if (operation === task && !stopping) show(update) }
                }
            } catch (error: Exception) {
                error.message ?: "Could not complete the Quest operation."
            } finally {
                task.close()
            }
            runOnUiThread {
                if (operation === task) {
                    operation = null
                    if (stopping) refresh() else show(message)
                    stopping = false
                }
            }
        }
    }

    private fun stop(message: String) {
        stopping = true
        operation?.close()
        show(message)
    }

    override fun onDestroy() {
        unregisterReceiver(usbEvents)
        operation?.close()
        operation = null
        apk?.close()
        worker.shutdownNow()
        super.onDestroy()
    }
}
