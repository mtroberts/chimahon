# Android testing releases

Publish a signed arm64 releaseTest APK for every testable change, including small fixes and intermediate builds. Do this before handoff unless the user requests local-only work. Keep the in-app updater disabled. Leave library and extension updates independent.

1. Check the live F-Droid index and Forgejo releases. Increment both the version name and Android version code for changed contents. Keep the package ID `app.chimahon.rt`.
2. Use the persistent signing key at `/persist/home/miles/.local/share/android-signing/chimahon.p12` on Legion, alias `chimahon`, with its sibling `chimahon.pass` as a password file. Never commit keys or passwords, substitute a debug key, or regenerate a missing key.
3. Publish the same verified APK to a versioned Forgejo release and to Augustine with `ssh augustine fdroid-publish < signed-arm64.apk`. A matching signed artifact can be reused.
4. Check the version, signer and SHA-256 in `https://augustine.fold-bee.ts.net:9443/fdroid/repo/index-v2.json` and include the release link and publication status in the handoff. Report failures explicitly.
