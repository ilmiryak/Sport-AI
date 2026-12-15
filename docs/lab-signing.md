# Lab APK updates

Permanently signed Sport AI Lab+ uses the package com.example.sportai.labstable. Legacy Lab uses com.example.sportai.lab. Android updates require the same signing certificate.

The workflow restores ANDROID_LAB_KEYSTORE_BASE64 from repository Actions secrets before Gradle runs. Tests still run without the secret. APK publication requires the secret and matching certificate fingerprints.

Generate the keystore only if no signing key exists. Preserve the active key and keep a private backup. The workflow normalizes the single PKCS12 private-key alias and checks the APK certificate using ApkVerifier.

For an initial setup, use JDK keytool in a private directory.

```powershell
keytool -genkeypair -keystore lab-debug.keystore -storepass android -keypass android -alias androiddebugkey -keyalg RSA -keysize 3072 -validity 10000 -dname "CN=Sport AI Lab"
[Convert]::ToBase64String([IO.File]::ReadAllBytes((Resolve-Path lab-debug.keystore)))
```

Save the output in the repository Actions secret ANDROID_LAB_KEYSTORE_BASE64. Keep an independent private backup of the keystore. Never commit it, print it in build logs or publish it as an artifact. Its default debug password is public, so possession of the file grants signing access.

The existing Lab APK used a temporary CI key. Lab+ installs beside it and cannot access its private database. The new key cannot update the legacy Lab installation. Preserve the old installation until data export and migration are available. Never delete it to work around a signature error.

The certificate fingerprint is published beside each APK. Compare it with the previously installed APK before recommending an update. A successful signature check alone does not demonstrate upgrade compatibility with an old APK.

To publish a Lab APK, run Build Android APK after setting the secret. Verify unit tests, APK verification and artifact upload all succeed.
