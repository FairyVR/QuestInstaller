package dev.questinstaller.desktop;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Locale;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;

record ApkFile(Path path, BasicFileAttributes attributes) {
    static ApkFile select(Path input) throws IOException {
        Path path = input.toRealPath();
        if (!input.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".apk")
                || !Files.isRegularFile(path)) {
            throw new IOException("Choose one standalone .apk file.");
        }
        BasicFileAttributes attributes = Files.readAttributes(path, BasicFileAttributes.class);
        try (var archive = new ZipFile(path.toFile())) {
            var manifest = archive.getEntry("AndroidManifest.xml");
            if (manifest == null || manifest.isDirectory()) {
                throw new IOException("This file has no APK manifest. Choose a standalone APK.");
            }
        } catch (ZipException e) {
            throw new IOException("This file is not a readable APK. Download it again and retry.", e);
        }
        return new ApkFile(path, attributes);
    }

    Path copyForInstall() throws IOException, InterruptedException {
        verifyUnchanged();
        Path copy = Files.createTempFile("quest-installer-", ".apk");
        try {
            try (var input = Files.newInputStream(path); var output = Files.newOutputStream(copy)) {
                byte[] buffer = new byte[64 * 1024];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    if (Thread.interrupted()) throw new InterruptedException();
                    output.write(buffer, 0, count);
                }
            }
            verifyUnchanged();
            return copy;
        } catch (IOException | InterruptedException e) {
            Files.deleteIfExists(copy);
            throw e;
        }
    }

    private void verifyUnchanged() throws IOException {
        var current = Files.readAttributes(path, BasicFileAttributes.class);
        if (!current.isRegularFile() || current.size() != attributes.size()
                || !current.lastModifiedTime().equals(attributes.lastModifiedTime())
                || !java.util.Objects.equals(current.fileKey(), attributes.fileKey())) {
            throw new IOException("The selected APK changed. Choose the file again before installing.");
        }
    }
}
