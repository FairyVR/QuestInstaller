package dev.questinstaller.desktop;

import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.*;
import java.awt.datatransfer.DataFlavor;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

public final class QuestInstallerApp {
    private final JFrame window = new JFrame("Quest Installer");
    private final JLabel apkLabel = new JLabel("Drop one APK here");
    private final JLabel deviceLabel = new JLabel("Headset: not checked");
    private final JTextArea status = new JTextArea(5, 45);
    private final JButton choose = new JButton("Choose APK");
    private final JButton tools = new JButton("Find Platform-Tools…");
    private final JButton check = new JButton("Check headset");
    private final JButton install = new JButton("Review install");
    private final JButton cancel = new JButton("Cancel");
    private Path adb;
    private ApkFile apk;
    private AdbClient.Quest quest;
    private Thread worker;

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (ReflectiveOperationException | UnsupportedLookAndFeelException ignored) {
                // Continue with Swing's standard look and feel.
            }
            new QuestInstallerApp().open();
        });
    }

    private void open() {
        adb = findAdb();
        var body = new JPanel();
        body.setBorder(BorderFactory.createEmptyBorder(18, 20, 16, 20));
        body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
        var title = new JLabel("Quest Installer");
        title.setFont(title.getFont().deriveFont(Font.BOLD, 25f));
        add(body, title);
        add(body, new JLabel("Install a standalone APK on a Quest over USB."));

        var drop = new JPanel(new BorderLayout());
        drop.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(new Color(150, 162, 172)),
            BorderFactory.createEmptyBorder(16, 14, 16, 14)));
        drop.setMaximumSize(new Dimension(Integer.MAX_VALUE, 60));
        drop.add(apkLabel);
        drop.add(choose, BorderLayout.EAST);
        drop.setTransferHandler(new TransferHandler() {
            @Override public boolean canImport(TransferSupport data) {
                return worker == null && data.isDataFlavorSupported(DataFlavor.javaFileListFlavor);
            }

            @Override public boolean importData(TransferSupport data) {
                if (!canImport(data)) return false;
                try {
                    var files = (List<?>) data.getTransferable().getTransferData(DataFlavor.javaFileListFlavor);
                    if (files.size() != 1 || !(files.get(0) instanceof File file)) {
                        show("Drop one standalone APK at a time.");
                        return false;
                    }
                    selectApk(file.toPath());
                    return true;
                } catch (Exception e) {
                    show("The drop could not be read. Use Choose APK to select it.");
                    return false;
                }
            }
        });
        add(body, drop);
        add(body, deviceLabel);
        var buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        for (var button : List.of(tools, check, install, cancel)) buttons.add(button);
        add(body, buttons);

        status.setEditable(false);
        status.setLineWrap(true);
        status.setWrapStyleWord(true);
        status.getAccessibleContext().setAccessibleName("Connection and installation status");
        add(body, new JScrollPane(status));

        var guide = new JButton("Setup guide");
        guide.addActionListener(event -> showGuide());
        add(body, guide);

        choose.addActionListener(event -> chooseApk());
        tools.addActionListener(event -> chooseAdb());
        check.addActionListener(event -> checkQuest());
        install.addActionListener(event -> confirm());
        cancel.addActionListener(event -> {
            if (worker != null) worker.interrupt();
        });
        window.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        window.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowClosing(java.awt.event.WindowEvent event) {
                if (worker == null) window.dispose();
                else show("Waiting on an operation. Click Cancel before closing.");
            }
        });

        window.setContentPane(body);
        window.pack();
        window.setMinimumSize(window.getSize());
        window.setLocationByPlatform(true);
        show(adb == null
            ? "Find your Platform-Tools installation, then connect the Quest."
            : "Connect your Quest, then click Check headset.");
        refresh();
        window.setVisible(true);
    }

    private static void add(JPanel panel, JComponent component) {
        component.setAlignmentX(Component.LEFT_ALIGNMENT);
        panel.add(component);
        panel.add(Box.createVerticalStrut(10));
    }

    private void chooseApk() {
        var picker = new JFileChooser();
        picker.setFileFilter(new FileNameExtensionFilter("Android APK", "apk"));
        picker.setAcceptAllFileFilterUsed(false);
        if (picker.showOpenDialog(window) == JFileChooser.APPROVE_OPTION) {
            selectApk(picker.getSelectedFile().toPath());
        }
    }

    private void selectApk(Path path) {
        apk = null;
        operate("Reading APK…", () -> ApkFile.select(path), selected -> {
            apk = selected;
            show(quest == null ? "APK selected. Check the headset connection." : "Ready to review the install.");
        });
    }

    private void chooseAdb() {
        var picker = new JFileChooser();
        picker.setDialogTitle("Select adb.exe, adb, or the platform-tools folder");
        picker.setFileSelectionMode(JFileChooser.FILES_AND_DIRECTORIES);
        if (picker.showOpenDialog(window) != JFileChooser.APPROVE_OPTION) return;
        Path chosen = picker.getSelectedFile().toPath().toAbsolutePath();
        if (Files.isDirectory(chosen)) chosen = chosen.resolve(adbName());
        if (!chosen.getFileName().toString().equalsIgnoreCase(adbName()) || !Files.isRegularFile(chosen) || !Files.isExecutable(chosen)) {
            show("Select adb from an extracted Android SDK Platform-Tools folder.");
            return;
        }
        adb = chosen;
        quest = null;
        show("Platform-Tools selected. Connect your Quest and click Check headset.");
        refresh();
    }

    private void checkQuest() {
        quest = null;
        var client = new AdbClient(adb);
        operate("Checking USB… Approve debugging inside the Quest if prompted.", client::findQuest,
            found -> {
                quest = found;
                show(apk == null ? "Quest connected and authorized. Choose an APK." : "Quest authorized. Review the install.");
            });
    }

    private void confirm() {
        ApkFile file = apk;
        AdbClient.Quest target = quest;
        var client = new AdbClient(adb);
        int choice = JOptionPane.showConfirmDialog(window,
            "Install " + file.path().getFileName() + " on " + target.model() + "?\n"
                + "A compatible version may replace the installed app.",
            "Review install", JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
        if (choice != JOptionPane.OK_OPTION) return;
        operate("Installing on " + target.model() + "…", () -> {
            Path staging = file.copyForInstall();
            try {
                client.install(target, staging);
            } finally {
                try {
                    Files.deleteIfExists(staging);
                } catch (IOException ignored) {
                    staging.toFile().deleteOnExit();
                }
            }
            return target.model();
        }, model -> show("Installed on " + model + ". Open it from Library → Unknown Sources."));
    }

    private <T> void operate(String message, Callable<T> action, Consumer<T> success) {
        show(message);
        worker = new Thread(() -> {
            try {
                T value = action.call();
                if (Thread.interrupted()) throw new InterruptedException();
                SwingUtilities.invokeLater(() -> completion(() -> success.accept(value)));
            } catch (InterruptedException e) {
                SwingUtilities.invokeLater(() -> completion(() -> {
                    quest = null;
                    show("Canceled. If an install had started, check Unknown Sources before retrying.");
                }));
            } catch (Exception e) {
                SwingUtilities.invokeLater(() -> completion(() -> {
                    quest = null;
                    show(e.getMessage() == null ? "Could not complete the operation." : e.getMessage());
                }));
            }
        }, "Quest Installer operation");
        worker.start();
        refresh();
    }

    private void completion(Runnable finish) {
        worker = null;
        finish.run();
        refresh();
    }

    private void refresh() {
        boolean idle = worker == null;
        apkLabel.setText(apk == null ? "Drop one APK here" : apk.path().getFileName().toString());
        deviceLabel.setText(quest == null ? "Headset: not checked" : "Headset: " + quest.model());
        choose.setEnabled(idle);
        tools.setEnabled(idle);
        check.setEnabled(idle && adb != null);
        install.setEnabled(idle && apk != null && quest != null);
        cancel.setEnabled(!idle);
    }

    private void show(String message) {
        status.setText(message);
        status.setCaretPosition(0);
    }

    private void showGuide() {
        String guide = "1. Download and extract Android SDK Platform-Tools if needed.\n"
            + "     Use Find Platform-Tools to select adb from the extracted folder.\n\n"
            + "2. Enable Developer Mode in the Meta Horizon mobile app.\n"
            + "     On Windows, install Meta's ADB driver if the Quest is not detected.\n\n"
            + "3. Connect the Quest with a USB data cable and click Check headset.\n"
            + "     Put on the headset and allow USB debugging when prompted.\n\n"
            + "4. Drop a standalone APK, choose Review install, then confirm.\n"
            + "     Find the installed app in Library → Unknown Sources.";
        Object[] options = { "Platform-Tools", "Quest setup", "Close" };
        int choice = JOptionPane.showOptionDialog(window, guide, "Setup guide", JOptionPane.DEFAULT_OPTION,
            JOptionPane.INFORMATION_MESSAGE, null, options, options[2]);
        if (choice == 0) browse("https://developer.android.com/tools/releases/platform-tools");
        if (choice == 1) browse("https://developers.meta.com/vr/documentation/native/android/mobile-device-setup/");
    }

    private void browse(String url) {
        try {
            Desktop.getDesktop().browse(URI.create(url));
        } catch (Exception e) {
            show("Open this address in your browser:\n" + url);
        }
    }

    private static Path findAdb() {
        List<Path> candidates = new ArrayList<>();
        String launcher = System.getProperty("jpackage.app-path");
        if (launcher != null) candidates.add(Path.of(launcher).toAbsolutePath().getParent().resolve("platform-tools"));
        for (String sdk : List.of("ANDROID_HOME", "ANDROID_SDK_ROOT")) {
            String path = System.getenv(sdk);
            if (path != null && !path.isBlank()) candidates.add(Path.of(path).resolve("platform-tools"));
        }
        String local = System.getenv("LOCALAPPDATA");
        if (local != null) candidates.add(Path.of(local, "Android", "Sdk", "platform-tools"));
        candidates.add(Path.of(System.getProperty("user.home"), "Android", "Sdk", "platform-tools"));
        String path = System.getenv("PATH");
        if (path != null) {
            for (String folder : path.split(java.util.regex.Pattern.quote(File.pathSeparator))) {
                if (folder.isBlank()) continue;
                try {
                    candidates.add(Path.of(folder));
                } catch (java.nio.file.InvalidPathException ignored) {
                    // Skip malformed PATH entries and keep looking.
                }
            }
        }
        return candidates.stream().map(folder -> folder.resolve(adbName()).toAbsolutePath())
            .filter(Files::isRegularFile).filter(Files::isExecutable).findFirst().orElse(null);
    }

    private static String adbName() {
        return System.getProperty("os.name").startsWith("Windows") ? "adb.exe" : "adb";
    }
}
