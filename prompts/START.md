# Build the Android-to-Quest installer prototype

Read AGENTS.md and README.md. Start with the Android app. Check available SDK, JDK and Gradle tooling, and determine whether a suitably licensed Android USB ADB implementation can be reused. Verify licenses and the library's USB authentication support before selecting it. Keep the implementation narrow.

1. Scaffold a Kotlin Android app with a single screen for APK selection, device connection and installation.
2. Use Android's system document picker for a local APK. Use Android USB host APIs to discover the Quest ADB interface and request permission. Establish a standard authenticated ADB session using a locally protected key. Prompt the user to approve debugging in the headset.
3. After explicit confirmation, install the selected APK on the chosen headset and report the installation result. Close the session on cancellation or disconnect and keep the UI responsive. Keep installation and error handling separate from UI.
4. Build locally. Verify connection, authorization, installation and launch with a USB-host-capable Android phone, Quest 3S in Developer Mode and a benign test APK when hardware is available. Record the phone model, headset OS, cable setup and observed results. Test permission denial and disconnect where practical.
5. Document reproducible build and sideload steps for the phone installer. Leave the Windows companion for the next milestone. Its initial scope is drag-and-drop and the same device status flow using an existing Platform-Tools installation.

Deliver a runnable phone prototype or state the concrete hardware or tooling blocker and what was verified. Keep the project local until remote repository creation is authorized.
