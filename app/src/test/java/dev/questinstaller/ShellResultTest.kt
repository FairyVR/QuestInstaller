package dev.questinstaller

import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ShellResultTest {
    @Test fun acceptsFragmentedSuccessAndExit() {
        val result = ShellResult()
        frame(1, "Success\n".toByteArray()).forEach { result.accept(byteArrayOf(it)) }
        frame(3, byteArrayOf(0)).forEach { result.accept(byteArrayOf(it)) }
        assertTrue(result.message(0).startsWith("Installed."))
    }

    @Test fun requiresExitStatusAndCompleteUpload() {
        val result = ShellResult()
        result.accept(frame(1, "Success".toByteArray()))
        assertThrows(IOException::class.java) { result.message(0) }
        result.accept(frame(3, byteArrayOf(0)))
        assertThrows(IOException::class.java) { result.message(10) }
    }

    @Test fun rejectsSuccessOnStderrOrWithNonzeroExit() {
        val stderrOnly = ShellResult()
        stderrOnly.accept(frame(2, "Success".toByteArray()) + frame(3, byteArrayOf(0)))
        assertThrows(IOException::class.java) { stderrOnly.message(0) }

        val failed = ShellResult()
        failed.accept(frame(1, "Success".toByteArray()) + frame(3, byteArrayOf(1)))
        assertThrows(IOException::class.java) { failed.message(0) }
    }

    @Test fun preservesInstallerErrors() {
        val failures = mapOf(
            "INSTALL_FAILED_UPDATE_INCOMPATIBLE" to "Signing conflict",
            "INSTALL_FAILED_INSUFFICIENT_STORAGE" to "insufficient storage",
            "INSTALL_FAILED_MISSING_SPLIT" to "standalone build",
            "INSTALL_FAILED_VERSION_DOWNGRADE" to "newer version",
        )
        for ((code, explanation) in failures) {
            val result = ShellResult()
            result.accept(frame(2, "Failure [$code]".toByteArray()) + frame(3, byteArrayOf(1)))
            val error = assertThrows(IOException::class.java) { result.message(0) }
            assertTrue(error.message.orEmpty().contains(explanation))
            assertTrue(error.message.orEmpty().contains(code))
        }
    }

    private fun frame(kind: Int, body: ByteArray): ByteArray =
        littleEndian(5 + body.size).put(kind.toByte()).putInt(body.size).put(body).array()
}
