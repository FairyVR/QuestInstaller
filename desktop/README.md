# Quest Installer for desktop

## Windows quick start

1. Sign in to GitHub and open the latest successful [Windows desktop package build](https://github.com/FairyVR/QuestInstaller/actions/workflows/desktop.yml?query=branch%3Amain). Download **QuestInstaller-Windows-x64** from **Artifacts**, extract the entire ZIP, and open `QuestInstaller.exe`. Keep the extracted files together. This unsigned preview includes Java.
2. Download and extract [Google's Android SDK Platform-Tools](https://developer.android.com/tools/releases/platform-tools) if you do not already have them. Click **Find Platform-Tools…** and choose the extracted folder. The app also checks your Android SDK and PATH automatically.
3. In the Meta Horizon mobile app, enable [Developer Mode](https://developers.meta.com/vr/documentation/native/android/mobile-device-setup/) for your headset. Wake it, plug it directly into the PC with a USB data cable, then click **Check headset**. Put on the Quest and approve **Allow USB debugging?**. Click **Check headset** again after approving. If Windows still cannot see the headset, follow Meta's Windows ADB driver instructions.
4. Drop one standalone `.apk` on the app or click **Choose APK**. Click **Review install** and confirm the file and headset. After success, open it on the Quest from **Library → Unknown Sources**.

**Setup guide** in the app has the same steps and links. The installer uses one authorized USB Quest at a time. Unplug other USB debugging devices when checking. For an interrupted install, check Unknown Sources before retrying. If the package manager reports a signing conflict, select an APK signed with the same key as the installed copy.

## Build or run locally

Install JDK 17 and make its `java` and `jpackage` available. From the repository root:

```powershell
.\gradlew.bat :desktop:test :desktop:jar
java -jar desktop/build/libs/quest-installer-desktop.jar
jpackage --type app-image --add-modules java.desktop --name QuestInstaller --input desktop/build/libs --main-jar quest-installer-desktop.jar --dest desktop/build/package
```

On Linux or macOS, use `./gradlew` for the first command. You can run the JAR with a graphical JDK and local Platform-Tools. Device support depends on the workstation's USB configuration.

Desktop package builds and tests are tracked separately from [Android-to-Quest hardware results](../README.md#verification). Windows-to-Quest installs still need hardware verification.
