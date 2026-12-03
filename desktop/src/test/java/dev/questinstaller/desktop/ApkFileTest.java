package dev.questinstaller.desktop;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import static org.junit.Assert.*;

public class ApkFileTest {
    @Rule public TemporaryFolder files = new TemporaryFolder();

    @Test public void stagesTheChosenApkAndDetectsReplacement() throws Exception {
        Path apk = archive("fixture.APK", "AndroidManifest.xml");
        ApkFile selection = ApkFile.select(apk);
        Path staged = selection.copyForInstall();
        try {
            assertArrayEquals(Files.readAllBytes(apk), Files.readAllBytes(staged));
        } finally {
            Files.delete(staged);
        }
        Files.writeString(apk, "replacement");
        assertThrows(IOException.class, selection::copyForInstall);
    }

    @Test public void rejectsNonApkArchivesAndCorruptFiles() throws Exception {
        Path bundle = archive("bundle.apk", "base.apk");
        Path corrupt = files.newFile("corrupt.apk").toPath();
        assertThrows(IOException.class, () -> ApkFile.select(bundle));
        assertThrows(IOException.class, () -> ApkFile.select(corrupt));
    }

    private Path archive(String filename, String entry) throws IOException {
        Path file = files.newFile(filename).toPath();
        try (var zip = new ZipOutputStream(Files.newOutputStream(file))) {
            zip.putNextEntry(new ZipEntry(entry));
            zip.write(new byte[] { 1, 2, 3 });
            zip.closeEntry();
        }
        return file;
    }
}
