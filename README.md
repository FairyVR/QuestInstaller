# Quest Installer

A phone-first tool for Quest owners who already have an APK and lack a computer to install it. The first target is Android over USB with Quest 3S. A Windows drag-and-drop companion follows after validating the phone path. iPhone and headset-only installation are separate research questions.

**Experimental prototype.** The Android app builds locally. Phone-to-Quest installation and launch are pending hardware verification.

## First milestone

On an Android phone with USB host support, pick a standalone APK through the system file picker, connect a Quest with a USB-C data cable, approve USB access on the phone, approve debugging in the headset, and tap Install. Confirm the test app opens from Library → Unknown Sources. The headset needs Developer Mode.

Use a small benign test APK for the first hardware check. The installer is generic and carries no bundled VRewind build. If no phone or headset is connected, report the hardware check as pending.

Provide clear recovery for no device, pending or denied authorization, disconnect, an unreadable APK, signing conflicts and insufficient storage. Confirm the actual Android package manager result before displaying success.

## Platform references

- [Android USB host APIs](https://developer.android.com/develop/connectivity/usb/host)
- [Meta Quest developer setup](https://developers.meta.com/vr/documentation/native/android/mobile-device-setup/)
- [Meta APK installation guide](https://developers.meta.com/vr/documentation/android-apps/enable-developer-mode/)
- [Android SDK Platform-Tools and terms](https://developer.android.com/tools/releases/platform-tools)

## Start

See [the implementation prompt](prompts/START.md).

## Build the Android prototype

Use JDK 17 and an Android SDK with Platform 35, Build Tools 35.0.0, and Platform-Tools. Set the paths for your machine. The checked-in wrapper uses Gradle 8.10.2 and the first build downloads dependencies.

```sh
export JAVA_HOME=/path/to/jdk-17
export ANDROID_HOME=/path/to/Android/Sdk
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$PATH"
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

## Sideload onto the phone and try an install

1. Enable USB debugging on the Android phone (Android 8.0 or newer), connect it to the workstation, and approve the workstation's debugging prompt. Run `adb -d install -r app/build/outputs/apk/debug/app-debug.apk` with only the phone attached. Alternatively, copy the installer APK to the phone and open it in Files. Android may ask for permission to install apps from that source.
2. Copy a small, benign standalone test APK onto the phone. Open **Quest Installer** and choose that file with **Choose APK**.
3. Disconnect the phone from the workstation. Enable Developer Mode on the Quest 3S, wake and unlock it, then connect it to the phone using a USB-C data cable. The phone must be the USB host. Select the Quest in the installer and grant the phone's USB permission.
4. Tap **Review install**, check the APK and headset, then tap **Install**. On first use, put on the headset and approve the USB debugging prompt for the phone installer. After the installer reports success, open the test app from **Library → Unknown Sources**.
5. Repeat with a new USB permission session and deny the phone's request. Check that installation stays unavailable and that you can retry. When practical, deny or leave the headset prompt unanswered and confirm that the installer reports the authorization timeout. During a separate attempt, disconnect the cable and verify the phone reports the loss and requires headset selection again. If the link drops near completion, check Unknown Sources before retrying.

The prototype requires a Meta USB device exposing an ADB interface and the ADB `shell_v2` feature. It stages the selected document temporarily in the phone's private cache and streams it to Android's package manager. It keeps its host key in Android Keystore and waits for the package manager's success output and exit status. It passes the normal update flag so a compatible APK can replace the same app. The Windows companion remains the next milestone, with drag-and-drop and the same device status flow using an existing Platform-Tools installation.

### USB ADB implementation

[charlesmuchene/adb](https://github.com/charlesmuchene/adb/tree/c68352580fbe7a6e6360bd7cdf2a8070ee0ada38) uses Android USB host mode and implements ADB token signing and public-key authorization. Its repository is Apache-2.0 licensed and its authentication uses JNI with bundled native crypto. This prototype uses Kotlin and Android Keystore to avoid that native dependency. It follows the [AOSP ADB implementation](https://android.googlesource.com/platform/packages/modules/adb/+/refs/heads/main/) and the [AOSP streamed-install command](https://android.googlesource.com/platform/packages/modules/adb/+/refs/heads/main/client/adb_install.cpp).

### Verification

| Check | Result |
| --- | --- |
| Local build | Debug APK assembled with JDK 17, Gradle 8.10.2, SDK 35 and Build Tools 35.0.0. |
| Local lint and signature | Android Lint and APK signature verification passed. |
| Package-manager result parsing | JVM tests cover fragmented output, incomplete transfers, missing exit status, and common install failures. |
| Workstation USB enumeration | A Quest 3S exposed an ADB-class USB interface on the workstation. |
| Android phone → Quest 3S | Pending. No Android phone was available through the workstation for sideload and end-to-end verification. Phone model, headset OS and phone-to-headset cable setup are unrecorded. |
| Hardware test cases | Phone USB permission, headset authorization, APK installation, launch, denial and disconnect recovery are pending. Other phone and headset combinations are untested. |

## License

[Apache License 2.0](LICENSE). See [third-party notices](THIRD_PARTY_NOTICES.md) for the Gradle Wrapper.
