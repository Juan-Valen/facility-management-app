# iOS app

## NFC key rings

The app reads only the UID of the NTAG215 sticker on a key ring (`NFCTagReaderSession`, ISO 14443 + ISO 15693),
written in Kotlin in `sharedUI/src/iosMain/.../NfcScanner.ios.kt`. `Info.plist` has `NFCReaderUsageDescription`.

**Free Apple team (current setup):** the NFC entitlement can't be signed, so it is **not** in the build
(`iosApp/NFC.entitlements.example` shows what to add with a paid account). Without it, "Start scan" tells the
user to use the fallback below or to type the tag.

**Fallback — Shortcuts NFC automation** (no entitlement needed; one automation per key ring):

1. Shortcuts app → *Automation* → *+* → *NFC* → *Scan* and hold the phone on the key ring; name it (e.g. "Ring 1.1").
2. Choose *Run Immediately*, action *Open URLs*, URL `weclean://nfc?tag=04A23B1C5D6E80` (that ring's UID, uppercase hex).
3. Tapping the ring now opens WeClean on the NFC screen with that tag: same flow as a real scan.

The `weclean` URL scheme is registered in `Info.plist` (`CFBundleURLTypes`) and handled in `ContentView.swift`
(`.onOpenURL` → `MainViewControllerKt.handleDeepLink`). Android handles the same link (`adb shell am start -d "weclean://nfc?tag=04A23B1C5D6E80"`).

**With a paid account:** add the entitlement from `NFC.entitlements.example`; the real scan then works with no code changes.
