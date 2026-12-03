package dev.questinstaller

import android.content.Context
import android.hardware.usb.UsbManager
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

internal class QuestInstall(
    private val context: Context,
    private val manager: UsbManager,
    private val port: QuestPort,
    private val apk: Uri,
) : Closeable {
    @Volatile private var canceled = false
    private var session: AdbUsb? = null

    fun run(status: (String) -> Unit): String {
        status("Reading the selected APK…")
        val staged = File.createTempFile("selected-", ".tmp", context.cacheDir)
        try {
            stage(staged)
            val size = staged.length()
            if (size == 0L) throw IOException("The selected APK is empty. Choose a standalone APK.")
            checkActive()
            if (manager.deviceList[port.device.deviceName] != port.device ||
                !manager.hasPermission(port.device)) {
                throw IOException("Quest USB access was lost. Select the headset and grant access again.")
            }
            val usb = AdbUsb(manager, port)
            synchronized(this) {
                if (canceled) usb.close()
                checkActive()
                session = usb
            }
            status("Connecting to the Quest…")
            usb.authenticate { status("Put on the headset and approve USB debugging.") }
            status("Installing the selected APK…")
            return staged.inputStream().buffered().use { input ->
                // The open descriptor remains readable after unlinking on Android.
                staged.delete()
                install(input, size, usb)
            }
        } finally {
            close()
            staged.delete()
        }
    }

    private fun stage(destination: File) {
        try {
            val source = context.contentResolver.openInputStream(apk)
                ?: throw IOException("The document provider returned no file.")
            source.use { input ->
                destination.outputStream().buffered().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        checkActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                    }
                }
            }
        } catch (e: Exception) {
            checkActive()
            throw IOException("Could not read or stage the APK. Choose a local file and check free phone storage.", e)
        }
    }

    private fun checkActive() {
        if (canceled) throw IOException("Install canceled.")
    }

    @Synchronized override fun close() {
        canceled = true
        session?.close()
        session = null
    }

    private fun install(input: InputStream, size: Long, usb: AdbUsb): String {
        // Only the staged byte count enters the command. The filename and URI stay on the phone.
        usb.send(OPEN, 1, 0, "shell,v2,raw:cmd package install -r -S $size\u0000".toByteArray())
        val opened = usb.receive()
        if (opened.command != OKAY || opened.arg1 != 1 || opened.arg0 == 0) {
            throw IOException("The headset refused the package installer connection.")
        }
        val remote = opened.arg0
        val result = ShellResult()
        var streamClosed = false

        fun receiveUntilAcknowledged(): Boolean {
            while (true) {
                val packet = usb.receive()
                if (packet.arg0 != remote || packet.arg1 != 1) {
                    throw IOException("Invalid response from the headset installer.")
                }
                when (packet.command) {
                    OKAY -> return true
                    WRTE -> {
                        result.accept(packet.data)
                        usb.send(OKAY, 1, remote)
                    }
                    CLSE -> {
                        usb.send(CLSE, 1, remote)
                        streamClosed = true
                        return false
                    }
                    else -> throw IOException("Unexpected response from the headset installer.")
                }
            }
        }

        var remaining = size
        while (remaining > 0 && result.exitCode == null && !streamClosed) {
            val length = usb.stdinChunkSize(remaining)
            val bytes = littleEndian(length + 5).put(0).putInt(length).array()
            var offset = 5
            while (offset < bytes.size) {
                val count = input.read(bytes, offset, bytes.size - offset)
                if (count < 0) throw IOException("The staged APK ended early. Choose the file again.")
                offset += count
            }
            usb.send(WRTE, 1, remote, bytes)
            remaining -= length
            receiveUntilAcknowledged()
        }
        if (!streamClosed && result.exitCode == null) {
            usb.send(WRTE, 1, remote, littleEndian(5).put(4).putInt(0).array())
            while (!streamClosed && result.exitCode == null) receiveUntilAcknowledged()
        }
        return result.message(remaining)
    }
}

internal class ShellResult {
    private val header = littleEndian(5)
    private val stdout = ByteArrayOutputStream()
    private val stderr = ByteArrayOutputStream()
    private var kind = 0
    private var remaining = 0
    var exitCode: Int? = null
        private set

    fun accept(data: ByteArray) {
        val source = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        while (source.hasRemaining()) {
            if (exitCode != null) throw IOException("Unexpected output after the package installer exited.")
            if (remaining == 0) {
                while (source.hasRemaining() && header.hasRemaining()) header.put(source.get())
                if (header.hasRemaining()) return
                header.flip()
                kind = header.get().toInt()
                remaining = header.int
                header.clear()
                if (kind !in 1..3 || remaining < 0 || (kind == 3 && remaining != 1)) {
                    throw IOException("Invalid package installer output.")
                }
            }
            val count = minOf(source.remaining(), remaining)
            if (kind == 3 && count == 1) {
                exitCode = source.get().toInt() and 255
            } else {
                val output = if (kind == 1) stdout else stderr
                val capture = minOf(count, 8192 - output.size())
                output.write(source.array(), source.position(), capture)
                source.position(source.position() + count)
            }
            remaining -= count
        }
    }

    fun message(bytesUnsent: Long): String {
        val stdoutText = stdout.toString(Charsets.UTF_8.name()).trim()
        val stderrText = stderr.toString(Charsets.UTF_8.name()).trim()
        if (exitCode == 0 && bytesUnsent == 0L && stdoutText == "Success") {
            return "Installed. Open the app from Library → Unknown Sources on the Quest."
        }
        val response = listOf(stdoutText, stderrText).filter(String::isNotBlank).joinToString("\n")
        val detail = when {
            "INSTALL_FAILED_UPDATE_INCOMPATIBLE" in response ||
                "INSTALL_PARSE_FAILED_INCONSISTENT_CERTIFICATES" in response ->
                "Signing conflict. Select an APK signed with the same key as the installed app."
            "INSTALL_FAILED_INSUFFICIENT_STORAGE" in response ->
                "The headset has insufficient storage. Free space and retry."
            "INSTALL_FAILED_VERSION_DOWNGRADE" in response ->
                "The headset already has a newer version. Select an APK with the same or newer version."
            exitCode == null -> "The headset closed the connection before confirming the install. Check Unknown Sources before retrying."
            else -> "The headset could not install the APK."
        }
        throw IOException(if (response.isBlank()) detail else "$detail\n\n$response")
    }
}
