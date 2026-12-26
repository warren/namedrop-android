<h1 align="center">
  <img src="docs/images/icon.svg" width="120" alt=""><br>
  NameDrop for Android
</h1>

<p align="center">
  Lightweight, rootless implementation of Apple NameDrop for Android devices.
</p>

<table align="center">
  <tr>
    <td align="center" valign="top" width="25%"><img src="docs/images/ready.png" alt="The app, ready to touch an iPhone"><br><sub>Landing page</sub></td>
    <td align="center" valign="top" width="25%"><img src="docs/images/share.png" alt="Choosing Share or Receive Only"><br><sub>Sharing/Receiving</sub></td>
    <td align="center" valign="top" width="25%"><img src="docs/images/receive.jpg" alt="Receiving a contact"><br><sub>Receiving a contact with a poster</sub></td>
    <td align="center" valign="top" width="25%"><img src="docs/images/edit.png" alt="Editing your contact card"><br><sub>Editing contact</sub></td>
  </tr>
</table>


## Requirements

- An AirDrop-compatible Android.
    - Most high-end Androids released ~early 2024 onwards work, but check android.com's [compatibility list](https://www.android.com/quick-share/with-iphone/) to be sure (scroll down to the FAQ).
- Android 16+ installed.
- "Display over other apps" permission.

## How to install

1) Download the latest APK from [Releases](https://github.com/warren/namedrop-android/releases).
2) Open it.
3) Walk through the in-app setup.
4) During setup, you'll be asked to authorize NameDrop to connect to restricted networks by running:
`adb shell settings put global uids_allowed_on_restricted_networks ${APP_ID}`
    - If you're like me and curious about the worst case scenario: NameDrop could theoretically use this permission to bypass your VPN or use a VPN that's already running (to send traffic to the internet).
        - Firstly, NameDrop doesn't do this -- you can check its source code.
        - Secondly, Android apps in general are already permitted to access the internet without notifying their user. So there's not really much NameDrop can do with this permission that other apps couldn't already do.
    - I recommend using a **wired connection to a computer with [adb](https://developer.android.com/tools/releases/platform-tools) installed** to run this command, but you can also theoretically do it via a terminal on the Android phone. Instructions are in the app.
5) Done!


## How it works

### Short version
When you exchange contacts, NameDrop will first wait to detect an iPhone over NFC. When it finds one, it performs a key exchange to introduce itself, then piggybacks on Android's built-in Quick Share software to send and receive contact data via peer-to-peer WiFi.

The code in this repo mainly provides a translation layer between iPhone data transfer protocols <--> Android data transfer protocols, plus a nice UI themed to look like iOS 18.

### Long version

1. **Touch (NFC)**
   - While the app is open, it repeats a cycle: 0.5 seconds sending Apple's NameDrop signal, then 2 seconds acting as an NFC card. The signal is an Enhanced Contactless Polling (ECP) frame: `6A 02 89 05 00 01 00 01`, then 6 bytes that start with `FF FF`, which makes the iPhone act as the reader.
   - The iPhone then talks to Apple's NameDrop applet (`com.apple.boop.SNAP`), which the app imitates using Android's host card emulation (HCE).
   - The phones swap CBOR messages, each containing an EC P-256 public key and a UUID. The app makes its key once, the first time it runs, and picks a new random UUID for every touch.
2. **Connect (Wi-Fi)**
   - The app opens Quick Share behind its own screen. Android then brings up `mosey0`, a direct Wi-Fi link between the two phones. It's compatible with AWDL, the link AirDrop uses, so nothing goes over the internet.
   - Android treats `mosey0` as a restricted network, which is why setup needs the `adb` command. The app ties all its traffic to that link until the swap is over.
   - Every 2 seconds, the app announces its UUID from the touch over multicast DNS (`<UUID>._asquic._udp.local`), which is how the iPhone finds it.
3. **Swap (HTTP/3)**
   - The iPhone connects over QUIC (UDP port 60192), encrypted with TLS 1.3. The app's certificate is self-signed with its P-256 key, and the iPhone accepts it because it got the same key over NFC.
   - The iPhone sends three requests: `/Hello`, `/Ask` and `/Exchange`. Their contents are Apple binary property lists.
   - The iPhone's card arrives in the `/Exchange` request as a vCard, and yours goes back in the response. The app holds that response for up to 25 seconds while you choose. If you pick Receive Only or don't answer, the response has no card in it.
4. **Finish**
   - About 1.2 seconds after replying (longer for a large card), the app closes Quick Share, which shuts the link down.
   - The card you received opens in your contacts app. If it has a Contact Poster (`X-WALLPAPER` in the vCard), the app converts it to a Google Contacts calling card (`X-CALL-BACKGROUND`).

## Limitations

The NameDrop app must be open while bumping phones. This is because Android doesn't permit sending NFC signals from the background (while this is possible, it requires invasive app permissions that I've avoided on purpose). For quicker access to NameDrop though, you may add its [shortcut tile](docs/images/tile.png) to Quick Settings.

Also, there is a minor limitation when using Android Contacts to import an existing contact card: the Calling Card/Poster image will not be imported. For some weird reason those images are stored behind Google Play Services, not the Contacts app. Exporting works fine though and you can set the poster image manually in NameDrop.

## Running this locally

You need JDK 17, the Android SDK (API level 37.2), and a real Android phone, since an emulator can't use NFC or connect to an iPhone over AirDrop.

1. Clone the repo:

       git clone https://github.com/warren/namedrop-android.git
       cd namedrop-android

2. Turn on USB debugging on the phone, plug it in, then build and install the app:

       ./gradlew :app:installDebug

3. Open NameDrop and follow the in-app setup.

If you already have the version from Releases, uninstall it first: the two are signed with different
keys. That erases your card, so export it before you do. You'll need to run the `adb` command again, because reinstalling gives the app a new ID.

To run the tests (no phone needed):

    ./gradlew :app:testDebugUnitTest

## Credits

Huge thanks to:
- enkai-liu's [namedrop-re](https://github.com/enkai-liu/namedrop-re-public), which explains the iPhone NFC handshake and HTTP/3 contact card exchange.
- kormax's [apple-enhanced-contactless-polling](https://github.com/kormax/apple-enhanced-contactless-polling), which documents the NFC signal that gets an iPhone's attention.


## License

[MIT](LICENSE), except for the libraries in [third_party](third_party/README.md) which have their own licenses.

Not affiliated with Apple or Google. Apple, AirDrop, and NameDrop are trademarks of Apple Inc. Android is a trademark of Google LLC.