# Quest Installer

A phone-first tool for Quest owners who already have an APK and lack a computer to install it. The first target is Android over USB with Quest 3S. A Windows drag-and-drop companion follows after validating the phone path. iPhone and headset-only installation are separate research questions.

**Experimental prototype.** Install and launch were verified on a Pixel 10 connected to a Quest 3S. See the hardware results before trying another combination.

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
2. Disconnect the phone from the workstation. Enable Developer Mode on the Quest 3S, wake and unlock it, then connect it to the phone using a USB-C data cable. The phone must be the USB host. Open **Quest Installer**, tap **Select Quest**, and grant the phone's USB permission.
3. Tap **Check connection**. Put on the headset and approve the USB debugging prompt for the phone installer. The check should report an authenticated Quest connection. If the Quest asks again during installation, approve the new prompt there.
4. Copy a small, benign standalone APK onto the phone. In Files, select it and tap **Share → Quest Installer**, or tap **Choose APK** in the installer. Review the file size and, when the phone can read them, the app name, package ID, and version.
5. Tap **Review install**, check the APK and headset, then tap **Install**. Wait for the transfer and the Quest's installation result. After success, open the test app from **Library → Unknown Sources**.

### Hardware test checklist

- Try both **Choose APK** and **Share → Quest Installer**. Confirm that a shared file stays at the review step until the user explicitly installs it.
- Install a benign test app and launch it. Try a same-signer update and confirm the updated app launches. If available, try the same package signed with a different key and verify the installer shows the signing error.
- Start a fresh USB permission session and deny the phone's request. Confirm that install and connection check stay unavailable and that selecting the headset again lets you retry.
- During another attempt, deny or leave the headset debugging prompt unanswered. Confirm the installer reports the authorization failure or timeout.
- Disconnect during a separate install and check that the phone reports the loss and requires headset selection again. If it drops near completion, check Unknown Sources before retrying.

Record the phone model, Android version, Quest model, Horizon OS version, cable or adapter type, and individual results. Keep serial numbers, USB IDs unique to the device, APKs, and debugging keys out of reports.

The prototype requires a Meta USB device exposing an ADB interface and the ADB `shell_v2` feature. It previews a copy in the phone's private cache and streams that same copy to Android's package manager. Choose a standalone APK. App bundles, split sets, and accompanying OBB data are outside the current install flow. It keeps its host key in Android Keystore and waits for the package manager's success output and exit status. It passes the normal update flag so a compatible APK can replace the same app. The Windows companion remains the next milestone, with drag-and-drop and the same device status flow using an existing Platform-Tools installation.

### USB ADB implementation

[charlesmuchene/adb](https://github.com/charlesmuchene/adb/tree/c68352580fbe7a6e6360bd7cdf2a8070ee0ada38) uses Android USB host mode and implements ADB token signing and public-key authorization. Its repository is Apache-2.0 licensed and its authentication uses JNI with bundled native crypto. This prototype uses Kotlin and Android Keystore to avoid that native dependency. It follows the [AOSP ADB implementation](https://android.googlesource.com/platform/packages/modules/adb/+/refs/heads/main/) and the [AOSP streamed-install command](https://android.googlesource.com/platform/packages/modules/adb/+/refs/heads/main/client/adb_install.cpp).

### Verification

| Check | Result |
| --- | --- |
| Local build | Debug APK assembled with JDK 17, Gradle 8.10.2, SDK 35 and Build Tools 35.0.0. |
| Local lint and signature | Android Lint and APK signature verification passed. |
| Package-manager result parsing | JVM tests cover fragmented output, incomplete transfers, missing exit status, and common install failures. |
| Workstation USB enumeration | A Quest 3S exposed an ADB-class USB interface on the workstation. |
| Pixel 10 phone-only smoke test | Android 17. The debug installer installed from the workstation and opened. The no-headset guidance displayed correctly, and the system picker loaded a 13 kB test APK with its app name, package ID, and version. Install remained unavailable with no headset selected. |
| Pixel 10 → Quest 3S | With Developer Mode enabled, the user confirmed phone USB access and headset debugging authorization through **Check connection**. The standalone version 1 test APK installed and opened from **Unknown Sources**. The user then shared version 2 from Files, reviewed its preview, installed it over version 1, and reopened the headset app showing version 2. The test APKs were signed with the same local debug key. |
| Remaining hardware cases | USB permission denial, headset debugging denial, signing conflicts, and disconnect recovery. Headset OS version and cable details have not yet been recorded. |

| Target combination | Android-to-Quest status |
| --- | --- |
| Pixel 10 (Android 17) → Quest 3S | Connection check, fresh install, launch, Android Share, and same-signer update passed. |
| Second Android phone brand → Quest 3S | Pending. |
| USB-host Android phone → Quest 3 | Untested. |
| USB-host Android phone → Quest 2 | Untested. |

## License

[Apache License 2.0](LICENSE). See [third-party notices](THIRD_PARTY_NOTICES.md) for the Gradle Wrapper.
