package dev.questinstaller.desktop;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

final class AdbClient {
    private static final Duration QUERY_TIMEOUT = Duration.ofSeconds(15);
    private static final Duration INSTALL_TIMEOUT = Duration.ofMinutes(15);
    private static final Pattern QUEST_MODEL = Pattern.compile(
        "(?i)(?:(?:Meta|Oculus) )?Quest(?: [A-Za-z0-9]+)*");
    private static final Pattern TRANSPORT = Pattern.compile("(?:^|\\s)transport_id:([0-9]+)(?:\\s|$)");

    private final Path executable;

    AdbClient(Path executable) {
        this.executable = executable;
    }

    Quest findQuest() throws IOException, InterruptedException {
        // -d asks the local ADB server for a single USB transport and rejects ambiguous setups.
        String serial = query("-d", "get-serialno").strip();
        if (serial.isBlank() || serial.lines().count() != 1 || serial.equals("unknown")) {
            throw new IOException("ADB could not identify a single USB headset.");
        }
        String transport = findTransport(serial, query("devices", "-l"));
        String model = query("-t", transport, "shell", "getprop", "ro.product.model").strip();
        if (!QUEST_MODEL.matcher(model).matches()) {
            throw new IOException("The selected USB device does not identify as a Meta Quest.");
        }
        return new Quest(serial, transport, model);
    }

    void install(Quest confirmed, Path apk) throws IOException, InterruptedException {
        if (!findQuest().equals(confirmed)) {
            throw new IOException("The USB headset changed. Check the connection and confirm it again.");
        }
        Result result = run(INSTALL_TIMEOUT, "-t", confirmed.transport(), "install", "-r", apk.toString());
        verifyInstall(result.exitCode(), result.stdout(), result.stderr());
    }

    static String findTransport(String serial, String deviceList) throws IOException {
        for (String line : deviceList.lines().toList()) {
            String[] fields = line.strip().split("\\s+", 3);
            if (fields.length >= 2 && fields[0].equals(serial)) {
                if (!fields[1].equals("device")) throw new IOException(connectionError(fields[1]));
                var transport = TRANSPORT.matcher(line);
                if (transport.find()) return transport.group(1);
                throw new IOException("ADB did not report a transport ID. Select a current Platform-Tools installation.");
            }
        }
        throw new IOException("The headset disconnected while checking the connection. Reconnect and retry.");
    }

    static void verifyInstall(int exitCode, String stdout, String stderr) throws IOException {
        if (exitCode == 0 && stdout.lines().anyMatch(line -> line.strip().equals("Success"))) return;
        String output = (stdout + "\n" + stderr).strip();
        String message;
        if (output.contains("INSTALL_FAILED_UPDATE_INCOMPATIBLE")
                || output.contains("INSTALL_PARSE_FAILED_INCONSISTENT_CERTIFICATES")) {
            message = "Signing conflict. Select an APK signed with the same key as the installed app.";
        } else if (output.contains("INSTALL_FAILED_INSUFFICIENT_STORAGE")) {
            message = "The Quest is low on storage. Free space and try again.";
        } else if (output.contains("INSTALL_FAILED_VERSION_DOWNGRADE")) {
            message = "The Quest has a newer version. Select an APK with the same or a newer version.";
        } else if (output.contains("INSTALL_FAILED_MISSING_SPLIT")) {
            message = "This APK requires other APK files. Select a standalone build.";
        } else if (output.contains("INSTALL_") || output.contains("Failure [")) {
            message = "The Quest package manager rejected this APK.";
        } else {
            message = "Install was not confirmed. Check Unknown Sources before retrying.";
        }
        String limited = output.length() > 1500 ? output.substring(0, 1500) + "…" : output;
        throw new IOException(limited.isBlank() ? message : message + "\n\n" + limited);
    }

    private String query(String... args) throws IOException, InterruptedException {
        Result result = run(QUERY_TIMEOUT, args);
        if (result.exitCode() != 0) throw new IOException(connectionError(result.stderr() + result.stdout()));
        return result.stdout();
    }

    private static String connectionError(String output) {
        String lower = output.toLowerCase(java.util.Locale.ROOT);
        if (lower.contains("unauthorized")) return "Put on the Quest and allow USB debugging, then check again.";
        if (lower.contains("more than one")) return "Unplug the other USB debugging devices, then check again.";
        if (lower.contains("offline")) return "The Quest is offline. Wake it, reconnect the cable, and check again.";
        if (lower.contains("permissions")) return "ADB cannot access the USB device. Check your USB driver or device permissions.";
        if (lower.contains("daemon") || lower.contains("server")) return "ADB could not reach its local server. Check your Platform-Tools installation.";
        return "No authorized Quest found over USB. Check Developer Mode, the USB data cable, and the headset prompt.";
    }

    private Result run(Duration timeout, String... args) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>(List.of(executable.toString()));
        command.addAll(List.of(args));
        ProcessBuilder builder = new ProcessBuilder(command);
        for (String name : List.of("ADB_SERVER_SOCKET", "ANDROID_ADB_SERVER_ADDRESS",
                "ANDROID_ADB_SERVER_PORT", "ADB_SERVER_PORT", "ANDROID_SERIAL")) {
            builder.environment().remove(name);
        }
        Process process = builder.start();
        try {
            var stdout = drain(process.getInputStream());
            var stderr = drain(process.getErrorStream());
            if (!process.waitFor(timeout.toSeconds(), TimeUnit.SECONDS)) {
                throw new IOException("ADB timed out. Check the USB connection and try again.");
            }
            try {
                return new Result(process.exitValue(), stdout.get(5, TimeUnit.SECONDS),
                    stderr.get(5, TimeUnit.SECONDS));
            } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException e) {
                throw new IOException("Could not read ADB output.", e);
            }
        } finally {
            if (process.isAlive()) process.destroyForcibly();
        }
    }

    private static FutureTask<String> drain(InputStream stream) {
        FutureTask<String> task = new FutureTask<>(() -> {
            try (stream) {
                byte[] buffer = new byte[4096];
                var text = new java.io.ByteArrayOutputStream();
                int read;
                while ((read = stream.read(buffer)) != -1) {
                    int keep = Math.min(read, 64 * 1024 - text.size());
                    text.write(buffer, 0, keep);
                }
                return text.toString(StandardCharsets.UTF_8);
            }
        });
        Thread reader = new Thread(task, "ADB output reader");
        reader.setDaemon(true);
        reader.start();
        return task;
    }

    record Quest(String serial, String transport, String model) {}
    private record Result(int exitCode, String stdout, String stderr) {}
}
