# Quest Installer project rules

Read README.md and prompts/START.md first.

- Build a standalone installer for user-selected APKs. Keep this project separate from VRewind source, signing material and distribution.
- Use standard Android USB host APIs and authenticated ADB. Require the phone's USB permission and the Quest's normal debugging authorization. Never use root, exploits, privilege escalation or consent bypass.
- Keep APKs and device information local. Do not commit APKs, device identifiers, ADB private keys or credentials.
- Only install the file the user selects on the device they confirm. Never automatically uninstall an existing app, force a downgrade or grant runtime permissions. Surface signing conflicts and other install errors.
- Verify Android-to-Quest behavior on actual hardware. Record build and device results separately. Keep untested combinations explicit.
- Work locally first. Ask before creating a remote repository or publishing software. The intended remote is a dedicated GitHub repo, separate from VRewind.
