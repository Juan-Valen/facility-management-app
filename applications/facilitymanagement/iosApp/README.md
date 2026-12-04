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

## Showing the app on a real iPhone (debug build, free team)

1. Start the server on the Mac (`server/README.md`); it listens on all interfaces, port 8080.
2. Find the Mac's Wi-Fi address: `ipconfig getifaddr en0` (e.g. `192.168.1.20`). iPhone and Mac on the same Wi-Fi.
3. In the app: ⚙︎ Settings → *Developer options* → *Server address* `192.168.1.20:8080` → *Save*, then close and reopen the app.
   Allow "Local Network" when iOS asks. (If an IP address doesn't work, try `http://<mac-name>.local:8080`.)
4. No server at hand? Turn on *Demo data* instead (same place): everything runs on built-in demo data,
   including NFC look-ups (demo tag `04A23B1C5D6E80`) and "register tag".

Developer options exist only in debug builds; release builds always use the HTTPS server and ignore these settings.
