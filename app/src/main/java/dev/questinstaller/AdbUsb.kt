package dev.questinstaller

import android.hardware.usb.*
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.os.SystemClock
import android.util.Base64
import java.io.Closeable
import java.io.IOException
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.Signature
import java.security.interfaces.RSAPublicKey

internal data class QuestPort(
    val device: UsbDevice,
    val adb: UsbInterface,
    val input: UsbEndpoint,
    val output: UsbEndpoint,
) {
    companion object {
        const val META_VENDOR_ID = 0x2833

        fun find(device: UsbDevice): QuestPort? {
            if (device.vendorId != META_VENDOR_ID) return null
            for (index in 0 until device.interfaceCount) {
                val intf = device.getInterface(index)
                if (intf.interfaceClass != 255 || intf.interfaceSubclass != 66 ||
                    intf.interfaceProtocol != 1) continue
                val bulk = (0 until intf.endpointCount).map(intf::getEndpoint)
                    .filter { it.type == UsbConstants.USB_ENDPOINT_XFER_BULK }
                val input = bulk.firstOrNull { it.direction == UsbConstants.USB_DIR_IN }
                val output = bulk.firstOrNull { it.direction == UsbConstants.USB_DIR_OUT }
                if (input != null && output != null) return QuestPort(device, intf, input, output)
            }
            return null
        }
    }
}

internal fun littleEndian(size: Int): ByteBuffer =
    ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)

private const val CNXN = 0x4e584e43
private const val AUTH = 0x48545541
internal const val OPEN = 0x4e45504f
internal const val OKAY = 0x59414b4f
internal const val WRTE = 0x45545257
internal const val CLSE = 0x45534c43
private const val MAX_PAYLOAD = 4096

internal class AdbUsb(manager: UsbManager, private val port: QuestPort) : Closeable {
    private val usb = manager.openDevice(port.device) ?: throw IOException("Could not open the Quest USB device.")
    @Volatile private var closed = false
    var maxPayload = MAX_PAYLOAD
        private set

    init {
        if (!usb.claimInterface(port.adb, false)) {
            usb.close()
            throw IOException("Could not claim the Quest ADB interface. Reconnect the cable and retry.")
        }
    }

    fun authenticate(awaitingApproval: () -> Unit) {
        send(CNXN, 0x01000000, MAX_PAYLOAD, "host::features=shell_v2\u0000".toByteArray())
        val key = AdbKey()
        var signed = false
        var offered = false
        val deadline = SystemClock.elapsedRealtime() + 60_000
        while (true) {
            val packet = try {
                receive(deadline)
            } catch (e: AdbTimeout) {
                if (offered) throw IOException("Debugging approval was denied or timed out. Retry and approve the prompt in the headset.")
                throw IOException("The Quest did not respond. Check Developer Mode and reconnect the USB data cable.", e)
            }
            when (packet.command) {
                CNXN -> {
                    if (!signed) throw IOException("The headset did not request authenticated debugging.")
                    val features = packet.data.decodeToString().trimEnd('\u0000')
                        .substringAfter("features=", "").substringBefore(';').split(',')
                    if ("shell_v2" !in features || packet.arg1 < 256) {
                        throw IOException("This headset does not support the required ADB install protocol.")
                    }
                    maxPayload = minOf(MAX_PAYLOAD, packet.arg1)
                    return
                }
                AUTH -> {
                    if (packet.arg0 != 1 || packet.data.size != 20 || offered) {
                        throw IOException("The Quest rejected debugging authentication. Reconnect and retry.")
                    }
                    if (signed) {
                        awaitingApproval()
                        offered = true
                        send(AUTH, 3, 0, key.publicKey())
                    } else {
                        send(AUTH, 2, 0, key.sign(packet.data))
                        signed = true
                    }
                }
                else -> throw IOException("Unexpected response during Quest debugging authorization.")
            }
        }
    }

    fun send(command: Int, arg0: Int, arg1: Int, bytes: ByteArray = ByteArray(0)) {
        val header = littleEndian(24).putInt(command).putInt(arg0).putInt(arg1)
            .putInt(bytes.size).putInt(checksum(bytes)).putInt(command.inv()).array()
        writeTransfer(header)
        if (bytes.isNotEmpty()) writeTransfer(bytes)
    }

    private fun writeTransfer(bytes: ByteArray) {
        if (closed || usb.bulkTransfer(port.output, bytes, bytes.size, 5_000) != bytes.size) {
            throw IOException("USB write failed. Check the cable and reconnect the Quest.")
        }
    }

    fun receive(deadline: Long = SystemClock.elapsedRealtime() + 120_000): Packet {
        val header = ByteBuffer.wrap(readTransfer(24, deadline)).order(ByteOrder.LITTLE_ENDIAN)
        val command = header.int
        val arg0 = header.int
        val arg1 = header.int
        val size = header.int
        val sum = header.int
        if (header.int != command.inv() || size !in 0..MAX_PAYLOAD) {
            throw IOException("Invalid ADB packet from the Quest.")
        }
        val data = readTransfer(size, deadline)
        if (checksum(data) != sum) throw IOException("ADB packet checksum failed.")
        return Packet(command, arg0, arg1, data)
    }

    private fun readTransfer(size: Int, deadline: Long): ByteArray {
        val data = ByteArray(size)
        var offset = 0
        while (offset < size) {
            if (closed) throw IOException("USB connection closed.")
            if (SystemClock.elapsedRealtime() >= deadline) throw AdbTimeout()
            val count = usb.bulkTransfer(port.input, data, offset, size - offset, 500)
            if (count > 0) offset += count
        }
        return data
    }

    fun stdinChunkSize(remaining: Long): Int {
        val size = minOf(remaining, (maxPayload - 5).toLong()).toInt()
        // End the USB payload with a short packet without relying on a separate zero-length write.
        return if ((size + 5) % port.output.maxPacketSize == 0) size - 1 else size
    }

    @Synchronized override fun close() {
        if (!closed) {
            closed = true
            usb.close()
        }
    }

    private fun checksum(data: ByteArray) = data.sumOf { it.toInt() and 255 }

    data class Packet(val command: Int, val arg0: Int, val arg1: Int, val data: ByteArray)
}

private class AdbTimeout : IOException("The Quest stopped responding. Check the cable and reconnect.")

private class AdbKey {
    private val entry: KeyStore.PrivateKeyEntry

    init {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val alias = "quest_usb_adb"
        if (!store.containsAlias(alias)) {
            KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, "AndroidKeyStore").apply {
                initialize(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
                    .setKeySize(2048)
                    .setDigests(KeyProperties.DIGEST_NONE)
                    .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1)
                    .build())
                generateKeyPair()
            }
        }
        entry = store.getEntry(alias, null) as KeyStore.PrivateKeyEntry
    }

    fun sign(token: ByteArray): ByteArray {
        // ADB supplies an already hashed SHA-1 token. Add the ASN.1 DigestInfo prefix for RSA.
        val sha1DigestInfo = byteArrayOf(0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b,
            0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14)
        return Signature.getInstance("NONEwithRSA").run {
            initSign(entry.privateKey)
            update(sha1DigestInfo)
            update(token)
            sign()
        }
    }

    fun publicKey(): ByteArray {
        val rsa = entry.certificate.publicKey as RSAPublicKey
        val modulus = rsa.modulus
        val radix = BigInteger.ONE.shiftLeft(32)
        val inverse = modulus.modInverse(radix).negate().mod(radix)
        val rr = BigInteger.ONE.shiftLeft(4096).mod(modulus)
        val payload = littleEndian(524).putInt(64).putInt(inverse.toInt())
        for (value in listOf(modulus, rr)) {
            repeat(64) { payload.putInt(value.shiftRight(it * 32).toInt()) }
        }
        payload.putInt(rsa.publicExponent.toInt())
        return (Base64.encodeToString(payload.array(), Base64.NO_WRAP) + " quest-installer\u0000").toByteArray()
    }
}
