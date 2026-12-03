package dev.questinstaller

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.text.format.Formatter
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.util.zip.ZipException
import java.util.zip.ZipFile

internal class ApkSelectionException(message: String) : IOException(message)

internal class SelectedApk private constructor(
    val file: File,
    val size: Long,
    val description: String,
) : Closeable {
    override fun close() {
        file.delete()
    }

    companion object {
        fun read(context: Context, uri: Uri): SelectedApk {
            if (uri.scheme != "content") throw ApkSelectionException("Choose one APK from the phone's Files app.")
            val resolver = context.contentResolver
            val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
            if (name != null && !name.endsWith(".apk", ignoreCase = true)) {
                throw ApkSelectionException("Choose a standalone .apk. App bundles and multi-APK archives are unsupported.")
            }
            val local = File.createTempFile("selected-", ".apk", context.cacheDir)
            try {
                val source = resolver.openInputStream(uri)
                    ?: throw ApkSelectionException("Could not open the APK. Save it locally and try again.")
                source.use { input ->
                    local.outputStream().buffered().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            if (Thread.currentThread().isInterrupted) throw IOException("File selection canceled.")
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                        }
                    }
                }
                if (!hasManifest(local)) {
                    throw ApkSelectionException("This file has no APK manifest. Choose a standalone .apk.")
                }
                val size = local.length()
                val fileName = name?.cleanDisplayText()?.ifBlank { null } ?: "Shared APK"
                val summary = describe(context.packageManager, local)
                val formattedSize = Formatter.formatShortFileSize(context, size)
                return SelectedApk(local, size, "$fileName · $formattedSize\n$summary")
            } catch (error: Exception) {
                local.delete()
                throw error
            }
        }

        private fun hasManifest(file: File): Boolean = try {
            ZipFile(file).use { it.getEntry("AndroidManifest.xml")?.isDirectory == false }
        } catch (_: ZipException) {
            false
        }

        private fun String.cleanDisplayText(): String = filterNot {
            it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt()
        }

        @Suppress("DEPRECATION")
        private fun describe(manager: PackageManager, file: File): String {
            val path = file.absolutePath
            val info = if (Build.VERSION.SDK_INT >= 33) {
                manager.getPackageArchiveInfo(path, PackageManager.PackageInfoFlags.of(0))
            } else {
                manager.getPackageArchiveInfo(path, 0)
            } ?: return "App details unavailable on this phone. Check that this is a standalone APK."

            val id = info.packageName
            val label = info.applicationInfo?.apply {
                sourceDir = path
                publicSourceDir = path
            }?.let { app -> runCatching { app.loadLabel(manager).toString().cleanDisplayText() }.getOrNull() }
            val versionCode = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
            val version = info.versionName?.let { "${it.cleanDisplayText()} ($versionCode)" } ?: versionCode.toString()
            return if (label.isNullOrBlank() || label == id) "$id · Version $version"
            else "$label\n$id · Version $version"
        }
    }
}
