<h1 align="center">
  <img src="docs/images/icon.svg" width="120" alt=""><br>
  NameDrop for Android
</h1>

<p align="center">
  Lightweight, rootless implementation of Apple NameDrop for Android devices.

  Use it to exchange contact cards with iPhone users!
</p>

<p align="center">
  <img src="docs/images/ready.png" width="18%" alt="The app, ready to touch an iPhone">
  <img src="docs/images/share.png" width="18%" alt="Choosing Share or Receive Only">
  <img src="docs/images/edit.png" width="18%" alt="Editing your contact card">
  <img src="docs/images/settings.png" width="18%" alt="Settings">
  <img src="docs/images/tile.png" width="18%" alt="The NameDrop tile in Quick Settings">
</p>

The UI shows it all. As you can see, you may write your own contact card and share it.

## Requirements

- An AirDrop-compatible Android.
    - Most Androids released ~early 2024 onwards work, but check on android.com's [compatibility list](https://www.android.com/quick-share/with-iphone/) to be sure (scroll down to the FAQ).
- Android 16+ installed.
- "Draw over other apps" permission.

## How to install

1) Download the latest APK from [Releases](https://github.com/warren/namedrop-android/releases).
2) Open it
3) Walk through the in-app setup.
    - During setup, you will need to run: `adb shell settings put global uids_allowed_on_restricted_networks ${APP_ID}`
        - This command adds NameDrop to Android's list of apps allowed to use restricted networks, because AirDrop's WiFi link is classified as restricted. You only need to run it once.
        - TODO: document danger of doing this
        - I recommend using a wired connection to a computer for this, but you can also theoretically do it via a terminal on the Android phone itself. Instructions are in the app.
        - Download adb here: [adb](https://developer.android.com/tools/adb)
3) Done!


## How it works

The phones recognize each other over NFC. Quick Share then brings up the Wi-Fi link that AirDrop
uses, and the cards cross it over HTTP/3. [PROTOCOL.md](docs/PROTOCOL.md) has the details.

TODO: unslop

1. **Touch:** while the app is open, it sends the NFC signal that iPhones look for. The iPhone
   answers, and the phones swap the keys they'll use to recognize each other.
2. **Connect:** the app opens Quick Share, which brings up the link. It runs directly between the two
   phones, so nothing goes over the internet.
3. **Swap:** the iPhone finds your phone on that link and connects, encrypted. You each pick Share or
   Receive Only, and your card goes only if you pick Share.
4. **Finish:** the link closes, and the card you received opens in your contacts app.

Contacts may only get saved by manually clicking "Save to Contacts"

## Known limitations

The app has to be open on screen for a touch to work. [LIMITATIONS.md](docs/LIMITATIONS.md) explains
why.

TODO: flesh out

## Running this locally

To build NameDrop yourself, use JDK 17 and the Android SDK and run:

    ./gradlew :app:assembleDebug

TODO: flesh out

## License

[MIT](LICENSE), except for the libraries in [third_party](third_party/README.md) which have their own licenses.

Not affiliated with Apple nor Google.
