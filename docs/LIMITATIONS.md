# Known limitations

## NameDrop only starts while the app is open

On an iPhone, NameDrop starts by bumping two unlocked phones together, with no app open. On
Android, NameDrop for Android must be **open on screen, with the phone unlocked**. If it's in the
background, or the phone is locked, a bump does nothing.

### Why

- An iPhone only starts NameDrop when the other phone's NFC poll carries Apple's Enhanced
  Contactless Polling (ECP) frame for NameDrop (PROTOCOL.md 2.1). Without it, the iPhone treats the
  Pixel as an ordinary phone or tag.
- An Android app can add a custom frame to the NFC poll only through **reader mode**
  (`NfcAdapter.enableReaderMode` with a polling-loop annotation).
- Android gives reader mode only to the app that is **open on screen (the resumed activity)**,
  and drops it when the app goes to the background. NfcService also applies it only while the
  screen is on and unlocked.
- So once the app leaves the screen, the Pixel stops sending the ECP frame, and the iPhone never
  starts NameDrop.

### What would remove it, and why we don't

- **A hidden system interface.** The feasibility prototype sent the frame from the background
  through NFC's internal binder interface. That only works with the `WRITE_SECURE_SETTINGS`
  permission granted over adb. This app deliberately doesn't ask for it: the permission lets an
  app change protected system settings, which is far more than NameDrop needs.
- **Root.** Out of scope: the app is no-root by design.
- **Support built into Android.** Background ECP polling would have to come from Google, in
  Android itself or in Quick Share.

### How the app keeps it quick

- Open the app and bump. While it's open, the app keeps the screen on and polls continuously.
- A Quick Settings tile opens it ready to go: swipe down, tap, bump. Add it from the app's Settings.

## Only tested on one phone

NameDrop for Android has only been tested on a **Pixel 10 with Android 17**. It borrows the AirDrop
link that Google's Quick Share brings up on phones with AirDrop support (PROTOCOL.md 3.2), so a phone
without that can't swap cards. The app shows a warning when it doesn't find that support. It doesn't
block setup, as another phone may package it differently.

It needs Android 16, the first version whose NFC can send the frame that gets an iPhone's attention, and
an NFC chip that supports it. On Android 17 the app can ask, and warns if the chip doesn't.
