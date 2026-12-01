# Universal Remote signing setup

Keep the PKCS12 key offline and backed up. Never commit it. Generate once on a trusted computer:
```
keytool -genkeypair -storetype PKCS12 -keystore universal-remote.p12 -alias universal-remote -keyalg RSA -keysize 3072 -validity 10000
keytool -list -v -storetype PKCS12 -keystore universal-remote.p12 -alias universal-remote
```
Use the SHA256 certificate fingerprint (not the APK hash). PKCS12 normally uses the same password for the store and key.
Set these four repository Actions secrets:
- REMOTE_KEYSTORE_BASE64 (base64 of the file)
- REMOTE_KEYSTORE_PASSWORD
- REMOTE_KEY_PASSWORD
- REMOTE_CERT_SHA256

On PowerShell, copy the base64 value directly to clipboard:
```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes((Resolve-Path .\universal-remote.p12))) | Set-Clipboard
```
Do not post the clipboard value or passwords in chat. Clear the clipboard afterward. Run the Universal Remote workflow on feat/universal-remote.
With all four secrets absent the workflow publishes DEBUG-PREVIEW only. Partial configuration or a fingerprint mismatch fails the build. SIGNED packages are re-signed debug builds, not production release builds yet. Existing debug installations signed by another certificate cannot be updated in place; a one-time reinstall may be required. Future updates require the same certificate and increasing versionCode. Keep the original key securely backed up.
