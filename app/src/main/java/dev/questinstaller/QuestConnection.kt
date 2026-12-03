package dev.questinstaller

import android.hardware.usb.UsbManager
import java.io.Closeable
import java.io.IOException

internal class QuestConnection(
    private val manager: UsbManager,
    private val port: QuestPort,
) : Closeable {
    @Volatile private var canceled = false
    private var session: AdbUsb? = null

    fun check(status: (String) -> Unit): String = withAdb(status) {
        "Authenticated Quest connection verified. Choose an APK to install."
    }

    fun <T> withAdb(status: (String) -> Unit, action: (AdbUsb) -> T): T {
        checkActive()
        if (manager.deviceList[port.device.deviceName] != port.device ||
            !manager.hasPermission(port.device)) {
            throw IOException("Quest USB access was lost. Select the headset and grant access again.")
        }
        status("Connecting to the Quest…")
        val usb = AdbUsb(manager, port)
        synchronized(this) {
            if (canceled) usb.close()
            checkActive()
            session = usb
        }
        try {
            usb.authenticate { status("Put on the headset and approve USB debugging.") }
            checkActive()
            return action(usb)
        } finally {
            close()
        }
    }

    fun checkActive() {
        if (canceled) throw IOException("Operation canceled.")
    }

    @Synchronized override fun close() {
        canceled = true
        session?.close()
        session = null
    }
}
