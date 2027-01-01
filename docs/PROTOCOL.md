# NameDrop on Android without root: protocol notes

What an Android phone has to do so a bumped iPhone runs NameDrop with it, swapping contact cards
both ways, with no root and nothing installed on the iPhone.

These notes are the design reference for this app: research into existing open-source work on
NameDrop, plus our own tests. They describe behaviour, byte layouts and timings, not code. Sources:

- **namedrop-re:** [enkai-liu/namedrop-re-public](https://github.com/enkai-liu/namedrop-re-public)
  (MIT), an existing open-source NameDrop implementation for a rooted Pixel 9. Its documentation
  and source are where the NFC handshake and HTTP/3 exchange details below come from.
- **ECP:** [kormax/apple-enhanced-contactless-polling](https://github.com/kormax/apple-enhanced-contactless-polling).
- **Our own no-root tests** on a Pixel 10 (Android 17, SDK 37) against an iPhone on iOS 26, 2026-12-20.
  Every "observed" timing below comes from those logs.

Status: every step below has worked end to end with the Pixel as the **NFC card**. This app always
makes the iPhone the reader, so the Pixel is always the card (2.5). The reader role (2.4, 4.4) is
documented for reference; without root, our poll never caught an iPhone acting as the card.

---

## 1. The whole flow at a glance

```
NFC   ECP     Pixel's reader polls with a NameDrop ECP frame; the iPhone answers as a peer
      SNAP    iPhone selects the boop applet; the phones swap ServerInfo (key + listener UUID)
      resume  6A88 redirect, field drops, iPhone re-selects ~1 s later and resumes the session
LINK  kick    Pixel opens Quick Share, which makes Google's "mosey" stack raise mosey0 (AWDL)
      bind    app binds its process to mosey0's Android Network (needs restricted-network access)
FIND  mDNS    Pixel announces <listenerUUID>._asquic._udp (+ _airdrop._tcp) on mosey0 every 2 s
QUIC  TLS     iPhone connects to [fe80::…]:60192, ALPN h3, TLS 1.3, cert key == SNAP key 1
HTTP  /Hello  -> /Ask -> /Exchange: their vCard in the request, ours in the response
END           reply acked -> close QUIC -> close Quick Share -> mosey0 goes away, Wi-Fi returns
```

Either phone can be the NFC card. Whoever is the card also runs the QUIC **server**; the reader is
the QUIC **client**. This app always takes the card role (2.5), so the Pixel is always the server.

---

## 2. NFC

### 2.1 ECP: making the iPhone treat us as a peer

An iPhone only starts NameDrop if the reader's poll carries Apple's **Enhanced Contactless Polling**
frame for NameDrop. Without it the iPhone treats the Pixel as a plain tag.

Frame (14 bytes; the NFC controller appends CRC_A, so don't include it):

```
6A 02 89 05 00 | 01 00 01 | P P R R R R
|  |  |  |  |    TCI        payload (6 bytes)
|  |  |  |  subtype 00
|  |  |  type 05 (AirDrop family)
|  |  config: high nibble flags, low nibble = len(TCI + payload) = 9
|  version 2
header
```

- **TCI** says which frame it is: `01 00 01` NameDrop, `01 00 00` AirDrop (the AirDrop frame's
  payload is six `00` bytes).
- **The payload must change on every burst.** iOS ignores a frame it has just seen.
- **The payload decides the roles.** The iPhone compares it, as an unsigned number, with its own
  random value. If ours is higher, the iPhone becomes the reader; if lower, it stays the card. So
  the first two bytes work as a role bias:
  - `C0 FF` + 4 random bytes: either role can happen (namedrop-re's default; it also marks our frames
    in sniffs, since no Apple device starts with it).
  - `FF FF` + random: forces the iPhone to read us, so we're always the card. **This app's choice** (2.5).
  - `00 FF` + random: the iPhone stays the card and we read it (namedrop-re uses this to send files).
- namedrop-re alternates NameDrop and AirDrop bursts. Whether the AirDrop frame matters for contacts
  is not established.

**How an ordinary app sends it on Android 17:** reader mode with a polling-loop annotation.

- `NfcAdapter.enableReaderMode(activity, callback, flags, extras)` with
  `extras["android.nfc.extra.READER_TECH_A_POLLING_LOOP_ANNOTATION"] = <14-byte frame>`.
  The constant is public from Android 17 (API 37). Android 16's NfcService already handles it, so use
  the string literal there; Android 15 doesn't have it at all (all three from AOSP source, not tested).
  An ordinary app can set it, and NfcService logs it as `setReaderMode: … annotation: …`.
- The NFC chip must support it, or NfcService refuses the whole reader-mode call. Android 17 has
  `NfcAdapter.isReaderModeAnnotationSupported()` to ask.
- Flags used: `FLAG_READER_NFC_A | FLAG_READER_SKIP_NDEF_CHECK | FLAG_READER_NO_PLATFORM_SOUNDS`
  plus `0x1000` (polling disable). Logged as `flags=0x1181`.
- **It only works in the foreground.** Reader mode belongs to the resumed activity. Re-arm in every
  `onResume`.
- **Duty cycle.** While reader mode is on, the phone is a reader and can't be polled as a card. The
  working cycle is 500 ms with reader mode on (annotated frames out), then 3000 ms off (we're
  a card the iPhone can poll). NfcService ignores annotation changes when it compares configs, so
  to push a new payload, re-arm with a different tech mask (e.g. toggle NFC-V) so it really
  reconfigures.
- **Why 3000 ms off.** Measured on 2026-12-31 with a Pixel 10 and one iPhone: 40 bumps of up to 10 s
  in random order. With 2000 ms off, 11 of 20 reached the boop applet; with 3000 ms, 19 of 20. In
  every miss the iPhone had read us as a plain tag (SELECT `D2760000850101`) instead. After such a
  read it came back for the boop applet in 3 of 12 bumps with 2000 ms and in 14 of 15 with 3000 ms.
  The boop SELECT almost always came 1.9 s after the annotated frames stopped, with either setting.
  So with 2000 ms the next burst starts right after the iPhone's visit, when it seems to miss it
  (our reading: it's still busy with the tag), and the two phones stay in step. Three tries from
  before a restart of the test (all misses, two of them with 3000 ms) aren't counted.
- **Other NFC chips get in the way.** A bank card in the phone's case was detected in nearly every
  cycle. How many bumps that costs wasn't measured.
- **Observed:** Pixel 10's NFC chip airs the frame unhooked and unrooted. The iPhone shows
  "AirDrop / Keep holding nearby to share".

### 2.2 Card role: HCE for the boop applet

Register a `HostApduService` (category `other`) with:

- `aid-prefix-filter A000000858`. The boop AID is `A0 00 00 08 58 04 4F 53 45 2E 43 48 2E 01`.
  5 bytes is the shortest prefix Android allows. Don't add a trailing `*`, because AOSP appends one
  itself and a double one is silently dropped as invalid.
- `shouldDefaultToObserveMode="false"`: in observe mode the controller listens but never answers.
- `requireDeviceUnlock="false"`, `requireDeviceScreenOn="false"` (we only run with the app on screen anyway).
- Call `CardEmulation.setPreferredService(activity, component)` while in the foreground.
- **No polling-loop filters.** A registered pattern makes the controller swallow matching frames
  system-wide while the app is installed.
- **NDEF isn't needed.** An iPhone tries Background Tag Reading (SELECT `D2760000850101`) first.
  The working no-root swaps had no NDEF AID armed (`routed[D2760000850101] -> false`), and the
  iPhone went straight on to the boop applet.

`processCommandApdu` must answer within the frame waiting time, **38.66 ms**. A real iPhone card
answers in 10.6–15.7 ms. Do no disk I/O or IPC in it: build every blob in advance.

### 2.3 SNAP: the handshake on the boop applet

`com.apple.boop.SNAP` is a CBOR-over-APDU exchange in **two NFC activations**. Card's view:

```
ACTIVATION 1
  <- 00 A4 04 00 0E <boop AID> 00                 SELECT
  -> A5 03 CE 01 01  90 00
  <- 00 CA 01 03 EE <reader ServerInfo, 238 B> 00 GET DATA, P2=03, Lc >= 150: ServerInfo push
  -> <our ServerInfo, 238 B>  90 00
  <- 00 CA 01 03 55 <capabilities, 85 B> 00       GET DATA, P2=03, small: capabilities push
  -> A2 01 19 02 CF 02 19 <sid hi> <sid lo>  6A 88   {1: 719, 2: session id} + REDIRECT
  (field drops: DEACTIVATED)
ACTIVATION 2  (~0.93–1.0 s later; observed 0.92–1.04 s)
  <- 00 A4 04 00 0E <boop AID> 00
  -> A5 03 CE 01 01  90 00
  <- 00 CA 01 04 0A A2 00 63 "1.1" 04 19 <sid>  00   RESUME: {0: "1.1", 4: session id}
  -> <the reader's capabilities blob, verbatim>  90 00
```

- `6A 88` here is a **redirect, not an error**. The reader comes back on a fresh activation.
- If the reader sends a lone 1–3 byte I-block instead of a push (≈200 ms after SELECT), the card
  answers with its ServerInfo unprompted.
- The **resume** (`00 CA 01 04`) is the signal that NFC is completely done. Use it as the trigger
  for the link (see 5.1).

**ServerInfo** (238 bytes for NameDrop; both sides send one, and the reader pushes first):

```
{ 0: "1.1",
  1: "com.apple.boop.SNAP",            service label (share sheet: "com.apple.airdrop.sharesheet", 248 B total)
  2: [ {0: "Bonjour", 1: 0} ],
  3: { 0: bytes(4)   CFAbsoluteTime, uint32 little-endian, seconds since 2001-01-01 UTC
       1: bytes(91)  DER SubjectPublicKeyInfo, EC P-256          <- "SNAP key 1"
       2: bytes(16)  UUID: the listener UUID for _asquic         <- "key 2"
       3: bytes(6)   token (meaning unknown; random works)
       4: bytes(64)  Ed25519 signature (iOS can't verify it at NFC time; self-signed works)
       5: 1 } }
```

- The card **echoes the reader's timestamp** (key 3.0) and **the reader's label** (key 1).
- The reader's own listener UUID is at key 3.2 of its ServerInfo. A reader-role Pixel needs it to
  find the iPhone's `_asquic` listener.
- namedrop-re finds the fields at fixed offsets after the `A6 00 44` anchor (map(6), key 0, bytes(4)).
  Timestamp +3, `02 50` at +101 then UUID at +103, `03 46` then token at +121. A real CBOR decoder
  is the cleaner choice for a rewrite.
- **The listener UUID can be fresh on every bump.** It only has to match what we announce over mDNS
  for that bump. The P-256 key stays the same (the TLS cert is tied to it).

**Capabilities** (85 bytes; the reader's second push, which the card hands back verbatim on resume):

```
{ 0: "1.1", 1: "com.apple.boop.SNAP", 2: [],
  3: { 5: 2, "RPKnownIdentityKey": 0, "RPSupportsApplicationLabelKey": 1 } }
```

**Redirect:** `{1: 719, 2: <session id>}`. Real cards sent 719 and 723 for key 1, meaning unknown.
The reader echoes key 2 in the resume.

### 2.4 Reader role

Not used by this app (2.5). Kept for reference and for debug-build experiments.

The same exchange with sides swapped, when our poll catches an iPhone that is acting as the card:

1. Activation 1: SELECT boop → push our ServerInfo (timestamp = now) → get theirs (save its
   listener UUID) → push capabilities → expect `6A88` + session id.
2. Activation 2, **within ~1.5 s** (a real iPhone reader returns in 0.92–0.97 s; the iPhone keeps
   card emulation up about 1 s after its 6A88): SELECT → `00 CA 01 04 {0:"1.1", 4:sid}` → `90 00`.
3. Then we're the QUIC **client**: find `<their UUID>._asquic._udp` on mosey0 and connect (4.4).

**Observed (feasibility prototype):** a single bump can run **both roles**. The iPhone reads our
card, and 1.5 s later our reader poll catches the iPhone too. The app must not let one role's
failure tear down the other.

### 2.5 Role strategy: the iPhone always reads

**Decision:** every ECP payload starts with `FF FF`, so the iPhone always becomes the NFC reader
and the Pixel is always the card. Both people still swap cards both ways: the NFC roles only decide
who starts the handshake and who runs the QUIC server.

**Why:**

- **An unrooted Pixel can't reliably read an iPhone.** The reader-mode flags that put our ECP frame
  on the air include hidden flag `0x1000`, and with it set the poll finds no tags at all. Dropping
  it (flags `0x181`/`0x189`) still sends the frame, but in two bumps with a `00 FF` bias (2026-12-21)
  our poll never found the iPhone, and the iPhone read us anyway.
- **Under `C0 FF` some bumps would hang.** The iPhone compares our payload with its own random
  value. With `C0 FF` it beats us roughly one bump in four, then waits as a card for a reader we
  can't run, and nothing happens.
- **The card role is proven.** It has completed every full swap so far, prototype and app,
  including the first bump with `FF FF` (2026-12-21: SELECT to their card received in 5.9 s).
- **It's simpler.** One path to build, test and support: our HCE card, our QUIC server, our mDNS
  announcement. No client, browser or role arbitration in the shipping flow.

**Cost:** if an iPhone ever drew a random value above `FF FF xx xx xx xx` it would stay the card
and the bump would do nothing. The payload's last 4 bytes are random, so this is about a 1 in
65,536 chance at worst; the next bump draws again.

**What stays in the code:** the reader role (SNAP reader, HTTP/3 client, mDNS browser) is built and
unit-tested, and reachable only in debug builds (`DEBUG_READER` turns on the `00 FF` bias and tag
polling). If a no-root way to read an iPhone turns up, it can be switched back on.

---

## 3. The AirDrop link without root

### 3.1 What the link is

Recent Pixels (8a, 9, 10 series) ship Google's **mosey** stack (`com.google.android.mosey`), an
AWDL-compatible link used by Quick Share's AirDrop interop. When it runs, an interface `mosey0`
appears. Android registers it as a **Network** with `TRANSPORT_WIFI_AWARE`, `NOT_METERED`,
`NOT_VPN`, `FOREGROUND`, and **without `NOT_RESTRICTED`** (it's a restricted network). It has an
IPv6 link-local address only.

### 3.2 Raising it: the Quick Share kick

An app can't ask mosey for the link. **Quick Share raises it whenever its send sheet is open.**
So when the link is needed, open Quick Share:

- `Intent(ACTION_SEND)`, type `text/plain`, some short text, targeted at the exported Quick Share
  activity inside `com.google.android.gms` (find it with `queryIntentActivities`: an exported
  activity whose name contains `nearby`/`sharing`, e.g. `.nearby.sharing.main.MainActivity`),
  plus `FLAG_ACTIVITY_NEW_TASK`.
- Cover it with a full-screen `TYPE_APPLICATION_OVERLAY` window so the user can't pick a device in
  the sheet (needs "Display over other apps"; see 6.2).
- **Observed:** `mosey0` appears **~1.2–1.6 s** after opening, and often **flaps once**: the
  first Network vanishes within ~100 ms and a new one (next network id, new link-local address)
  comes up ~1.1 s later.
- **Closing it:** bring our own activity back to the front. With Quick Share gone from the front,
  mosey0 drops in under 3 s. Pressing Back on Quick Share does the same.
- **Side effect:** Wi-Fi disconnects while mosey0 is up ("STA and mosey on the same band"), and
  the phone falls back to mobile data. Wi-Fi returns within ~6 s after mosey0 goes.
- **Observed:** over mosey0, Quick Share also sees real Apple devices nearby, and mosey_daemon
  carries our `_asquic` mDNS records into AWDL frames ("Registering synthetic SR TLV for mDNS
  _asquic._udp.local").

### 3.3 Using it: restricted-network access

Apps can't see or use restricted networks unless their uid is on the global setting
**`uids_allowed_on_restricted_networks`** (a `;`-separated list of uids).

- It can only be written over adb (`settings put global …`) or by an app holding
  `WRITE_SECURE_SETTINGS`. The plan for this app is a one-time adb step, with no
  `WRITE_SECURE_SETTINGS` grant.
- The entry is keyed by **uid**. An app update keeps the uid; uninstalling and reinstalling
  gives a new one, so the step has to be redone. Remove the entry before uninstalling, so a later
  app with the same uid doesn't inherit it.
- Writing it replaces the whole list, so the app's command keeps the uids already there and says
  whose they are. Uninstalled apps' uids stay on the list, and those have no name to show.
- Being on the list also lets the app bypass VPN rules. Say so to users.

With access:

1. Watch for the network: `registerNetworkCallback` with
   `NetworkRequest.Builder().clearCapabilities().build()` (a default request excludes restricted
   networks), and pick the one whose `LinkProperties.interfaceName` starts with `mosey` (namedrop-re
   also accepts `awdl`/`llw`).
2. `ConnectivityManager.bindProcessToNetwork(network)`. netd then marks our sockets for that
   network and routes replies through mosey0. Re-bind on every flap (each one is a new Network).
3. **Observed:** a UDP send on mosey0 succeeds, and an iPhone reaches our QUIC server through it.

---

## 4. Discovery and the exchange

### 4.1 mDNS announcement (card role)

The iPhone finds us by resolving `<listenerUUID>._asquic._udp.local` over the link. Announce
unsolicited, by multicast to `ff02::fb` scoped to mosey0, **every 2 s**, from **source port
5353** (iOS discards mDNS responses from any other port, per RFC 6762 §6.7). Binding 5353 next to
the system's mDNS socket works with `SO_REUSEADDR` + `SO_REUSEPORT`.

One response packet (flags `0x8400`, no questions):

| Owner | Type | Class | TTL | Data |
|---|---|---|---|---|
| `_asquic._udp.local` | PTR | IN | 4500 | `<UUID>._asquic._udp.local` |
| `<UUID>._asquic._udp.local` | SRV | IN + cache-flush | 120 | prio 0, weight 0, port 60192, target `<uuid>.local` |
| `<UUID>._asquic._udp.local` | TXT | IN + cache-flush | 4500 | empty (single `00` byte) |
| `_airdrop._tcp.local` | PTR | IN | 4500 | `<12 hex>._airdrop._tcp.local` |
| `<12 hex>._airdrop._tcp.local` | SRV | IN + cache-flush | 120 | port 8770, target `<uuid>.local` |
| `<12 hex>._airdrop._tcp.local` | TXT | IN + cache-flush | 4500 | `flags=1019` |
| `<uuid>.local` | AAAA | IN + cache-flush | 120 | mosey0's current link-local address |

- Instance name **uppercase** UUID; SRV target **lowercase** UUID. This copies a captured real announcement.
- `<12 hex>` = the first 12 hex digits of the UUID, without dashes.
- **Re-read the AAAA before every send.** mosey0's address changes on every flap.
- When the UUID changes (new bump), send a **goodbye** for the old one first: every record with TTL 0.
- `_airdrop._tcp` is the classic AirDrop service. The iPhone POSTs `/Discover` to it during
  NameDrop (4.3). Whether NameDrop needs it is untested; announcing it costs nothing.

### 4.2 QUIC and TLS (card role = server)

- UDP port **60192**, ALPN **`h3`**, TLS 1.3, no SNI.
- **Certificate:** self-signed X.509 whose public key **is SNAP key 1** (the P-256 key from the
  ServerInfo). iOS accepts it because the key matches what NFC delivered. No Apple CA, no Apple ID.
  A real iPhone's leaf has an empty subject and issuer. namedrop-re adds SAN `DNS:<uuid>.local` and
  EKU serverAuth + clientAuth.
- **Client certificate:** an iPhone acting as server only answers `/Hello` if *our* client
  certificate carries our SNAP key 1, so the same cert serves both roles. The iPhone's own server
  cert is a per-bump anonymous leaf (we don't verify it).
- **The iPhone's ClientHello carries a post-quantum key share (X25519MLKEM768)**, so it spans two
  Initial packets. Servers that reject a non-final Initial with little CRYPTO data must have that
  check off.
- An iPhone may send its first Initial in a **1042-byte** datagram, below QUIC's 1200-byte minimum.
  The server has to accept it.
- Keep the advertised `max_udp_payload_size` around **1350** (namedrop-re's tuning for mosey0).
- **Cap the probe-timeout backoff.** On mosey0, packets can stop for seconds. With uncapped
  doubling, the probe gaps grew to 5–10 s and a recovered path sat idle.
- Idle timeout must exceed the consent wait (≥ 60 s), because `/Exchange` can wait on a person.
- Large stream/connection windows only matter for AirDrop file uploads.

namedrop-re's Android stack, for reference: Kwik 0.12.1 (QUIC) + Agent15 (TLS) + Flupke 0.9.4
(HTTP/3), all LGPL-3.0. The P-256 key is loaded through a PKCS12 KeyStore (Agent15's PEM path is
RSA-only), and X25519 goes through Conscrypt's `XDH`. Kwik needs three patches (the payload size,
the Initial minimum and the PTO cap, all above). Flupke needs one (4.3).

### 4.3 HTTP/3 requests

All bodies are **binary plists**, `content-type: application/octet-stream`, user agent
`AirDrop/1.0`. **iOS sends no `:authority` and no `Host`** (a scoped link-local address isn't a
valid authority). A strict HTTP/3 server rejects every request for that, and the iPhone shows
"Waiting…" then "Error Sharing". Accept requests with only `:method` + `:path`. As a client,
send `:method`, `:scheme https`, `:path`, and no `:authority`.

**Order the iPhone uses (card role, observed):**

```
HTTPS/1.1 POST /Discover  on _airdrop._tcp :8770   ~0.1–0.5 s after we announce
QUIC handshake            on _asquic :60192        ~0.7–2 s after we announce
h3 POST /Hello
h3 POST /Ask
h3 POST /Exchange         sent once the iPhone user taps Share (or Receive Only)
```

`/Hello`

- Request: `{ id: {id: <TransferID>}, featureFlags: 3, contextType: {unknown: {}} }`
- Response: `{ id: {id: <our listener UUID>}, featureFlags: <echo, default 3>, contextType: <echo> }`

`/Ask`

- Request (as an iPhone client sends it): `{ TransferID: {id: <UUID, uppercase>},
  TransferType: {exchange: {type: "vcf"}}, SenderID: <peer listener UUID, uppercase>,
  SenderComputerName, SenderModelName: "iPhone", Items: [], Files: [], ConvertMediaFormats: false }`
  - iOS 27.2 also sends `SenderRecordData` (~3.7 KB of data; not parsed or needed so far).
- Response: `{ ReceiverModelName, ReceiverComputerName }` (accept right away)

`/Exchange`

- Request: `{ TransferID: {id}, FullName: <string>, Handle: <dict>, VCardData: <data> }`
  - **Receive Only** = a request with the `TransferID` alone.
  - `Handle` is one contact point: `{ phone: {_0: "<digits>"} }` or `{ email: {_0: "<address>"} }`.
    The phone form is confirmed from a real iPhone (`{phone: {_0: "1832…"}}`). **Without a Handle,
    the iPhone drops our card**, but an empty one is enough: a card with only a name, or only a photo
    (`FullName` empty too), sent with `{phone: {_0: ""}}`, arrives (both confirmed with a real iPhone).
  - Observed iPhone card: 57 KB (it includes a photo).
  - iOS 27.2 also sends `IdentityShareInfo`: `{ ReceiverAppleID, ReceiverDeviceIRKData (16 B),
    ReceiverEdPKData (32 B), ReceiverIDSDeviceID, RapportFeatureFlags }`. Not needed for the swap.
    It is the only extra key: the Contact Poster travels inside `VCardData` (see 4.6).
- Response: the same shape. `TransferID` echoed, plus our `FullName`, `Handle` and `VCardData`
  if our user chose Share, or the `TransferID` alone for Receive Only. **Hold the response until
  our user chooses** (the iPhone waits for it; namedrop-re waits up to 55 s, then answers Receive Only).
- **Observed:** our 14 KB reply was acked by the iPhone 69–495 ms after we sent it.

`/Discover` (HTTPS/1.1 on 8770, classic AirDrop)

- Response: `{ ReceiverMediaCapabilities: <data '{"Version": 1}'>, ReceiverComputerName,
  ReceiverModelName, IsAirDropable: true, DeviceSupportFlags: 0x1B3FB }`
- Answering it is part of every working swap so far. Whether skipping it breaks NameDrop is untested.

### 4.4 Reader role = client

Not used by this app (2.5).

1. Get the link up (5.1), then listen to mDNS on mosey0 for `<their UUID>._asquic._udp.local` (12–15 s budget).
2. Connect QUIC to the scoped address and port it gives, presenting our cert as the client certificate.
3. `/Hello` → `/Ask` (long timeout: the iPhone user decides here) → wait for our user's choice →
   `/Exchange` with our card, or the TransferID alone. Their card comes back in the response.
4. **Ride out the flap:** if the interface disappears while you search, wait for the next mosey0
   Network and search again. Don't fail the bump.

### 4.5 What a card can carry

`VCardData` is a plain vCard 3.0, the same format Contacts exports.

**What an iPhone sends.** Name (`N`, `FN`), the phone numbers and emails its user ticks, and the
contact photo (`PHOTO;ENCODING=b;TYPE=JPEG`, most of a 57 KB card). Apple: NameDrop shares
"your name, the phone number or email address you choose, and Contact Poster information", and
not the rest of the card (home address, birthday; pronouns not by default).
From an iPhone without a poster, "Contact Poster information" reached us only as the `PHOTO`. An
iPhone with a poster also sends the poster itself, inside the vCard (4.6).

**What an iPhone keeps from us (tested 2026-12-21, iOS 27.2).** Everything in a full vCard:
two `TEL`s with labels (mobile, work), `EMAIL` (work), `URL` (home), `ADR` (home), `BDAY`,
`X-SOCIALPROFILE;type=twitter` (shown as "Twitter @example"), `NOTE`, `ORG` with department,
`TITLE`, `NICKNAME`, and a 400 x 400 JPEG `PHOTO` (13 KB card in all). The saved contact showed the
photo large, tinted its background from the photo's colours, and listed every field.

- **`NICKNAME` becomes the big name** on the iPhone's contact screen, with the real name under it.
  Don't send one unless the user wants that.
- So we can offer more than an iPhone does (it only lets its user pick numbers and emails), but
  the user should choose what goes out, field by field.

### 4.6 The Contact Poster

Seen 2026-12-23 from an iPhone with a photo poster (iOS 27.2): the poster rides in the vCard as two
extra properties, which made that card 4.3 MB.

- **`X-WATCH-WALLPAPER-IMAGE-DATA`**: base64 of a small HEIC still of the poster (74 KB), for
  Apple Watch.
- **`X-WALLPAPER`**: base64 of a keyed archive (`NSKeyedArchiver` binary plist) whose root object
  is a `CNWallpaper`: `_posterArchiveData` (a ZIP, about 3 MB), `_metadata`,
  `_contentIsSensitive`, `_sharedToMe`, `version` 5.

The ZIP is Apple's poster bundle. What matters for drawing it:

| Path | What it is |
|---|---|
| `manifest.plist` | the poster's maker (`com.apple.PhotosUIPrivate.PhotosPosterProvider` for a photo) and role (`PRPosterRoleIncomingCall`) |
| `configuration/versions/0/contents/<id>/output.layerStack/Contents.json` | the layers and the layout, below |
| `…/output.layerStack/portrait-layer_background.HEIC` | the photo, cropped to the visible part (opaque) |
| `…/output.layerStack/portrait-layer_foreground.HEIC` | the subject cut out (with alpha), same size |
| `…/output.layerStack/*-backfill.HEIC` | the whole photo at half size, for when iOS shifts the layers as the phone tilts |
| `configuration/versions/0/…titleStyleConfiguration.plist` | the name's look: font (SF Pro, weight 510), colour (`vibrantMaterialColor`, white at 0.5 that iOS blends with the photo) |
| `…/contents/ConfigurationModel.plist`, `input.segmentation/…` | how the poster was edited (the original photo, the cut-out mask); not needed to draw it |

`Contents.json` gives sizes in the original photo's pixels with the origin at the **bottom left**:
`imageSize`, `visibleFrame` (the part that fills the screen), `timeFrame` (where the name goes, near
the top), each layer's `frame` and `zPosition` (background 0, foreground 50), `depthEnabled` and
`clockLayerOrder` (`ClockAboveBackground`: the name sits between the two layers, so the subject's
head can overlap it).

- **The background and foreground images are the visible part exactly** (1216 x 2636 for a
  1217 x 2638 `visibleFrame`); their `frame`s are a little larger, for the tilt motion. Draw them
  over the visible frame, not their frames.
- **An iPhone accepts a poster from us.** Sending an iPhone's own `X-WALLPAPER` back inside our
  card (a debug test) made that iPhone show it for our contact. A poster bigger than a few hundred
  KB needs the link held open until it has arrived (5.2).
- **It also accepts one made from scratch** (tested 2026-12-24, `PosterMaker`). Enough for it:
  `manifest.plist`, the small `com.apple.posterkit.provider.*` archives, `titleStyleConfiguration.plist`, `ConfigurationModel.plist`, `style.plist`,
  `Contents.json` with only the `background` and `background-backfill` layers (`depthEnabled` false),
  and those two images. No cut-out, no `input.segmentation`, no home-screen settings. HEIC made by
  Android's own encoder is fine, but check it: the Pixel 10's sometimes leaves a dark patch in a
  smooth area, depending on the size and quality.

### 4.7 Saving a poster on Android: the Google calling card

Google Contacts has its own full-screen contact picture, the calling card. There is no public API
for it, but Google Contacts (4.94) reads one from an imported vCard, so handing it a card takes no
contacts permission. Tried 2026-12-24 on a Pixel 10: the saved contact showed the calling card.

- **`X-CALL-BACKGROUND;ENCODING=B;TYPE=JPEG`**: a base64 image, folded like `PHOTO`. We send the
  poster's background and foreground flattened into one 1080 px wide JPEG, without the name
  (Contacts draws that itself).
- **`X-CALL-BACKGROUND-METADATA`** (optional, we don't send it): JSON for the look of the name
  (`color_hex_alpha`, `slant`, `width`, `weight`, `grade`, `roundness`).
- **Take Apple's poster properties out first.** Contacts can't use them, and with them in (a 4.3 MB
  card) its import sheet stayed blank for about 20 s. Without them it fills in within 2 s.

This is undocumented, so a Contacts update could drop it. The contact would still save, just
without the calling card.

---

## 5. Timing rules learned the hard way

Each rule cost one failed test before we learned it.

### 5.1 Open Quick Share only after the SNAP resume

Quick Share's tap-to-share feature turns on **its own NFC reader mode** (`setReaderMode` from
gms) as soon as the sheet opens. That **kills our card emulation**. Opened right after the
ServerInfo push, it cut the NFC session before the iPhone's resume, and the iPhone never moved on
to QUIC.

- Card role: open Quick Share on the resume (`00 CA 01 04` answered). Fall back after ~2.5 s
  without one.
- Reader role: open it after our resume succeeds.
- Observed from resume to Quick Share open: ~20 ms. From resume to mosey0 up: ~1.3 s.

### 5.2 Keep the link up until our `/Exchange` reply is acked

The iPhone's card arrives in the `/Exchange` **request**. Our card goes in the **response**, and
the response waits for our user. Closing Quick Share when their card arrives drops the link
mid-exchange, and then the iPhone sits on "Waiting" while the Pixel says "Sharing failed".

- End the kick when the QUIC connection closes after the `/Exchange` reply is **acknowledged**
  (namedrop-re watches Kwik's ack state, capped at ~5 s), then wait ~2 s more. The iPhone never
  closes, so we close 1.2 s after our reply.
- **Close a few seconds after answering `/Exchange` whatever happens.** The iPhone can hang up
  before a short Receive Only reply is written; waiting for the ack then leaves the link (and the
  cover, with their card on it) up until a timeout.
- Give the whole kick a timeout **longer than the consent wait** (we use 25 s for the consent wait,
  then 30 s). Keep both short: the cover blocks the phone the whole time, so it also gives up on its
  own after 45 s.

### 5.3 Ask Share / Receive Only on whatever is on top

During the swap, Quick Share and our cover are on top of everything. A consent prompt inside our
own activity is invisible, so the user can't answer it, and the iPhone gets Receive Only after 55 s.

- Put the cover up right after the `6A88` redirect, about a second before the link opens, so the phone
  reacts as soon as the iPhone does. Not at the first SELECT: drawing it blocks the main thread, which
  also answers the iPhone, while after the redirect the iPhone is quiet for ~0.9 s. Take it down again
  if neither a resume nor the link follows.
- An earlier sign: `CardEmulation.NfcEventCallback.onRemoteFieldChanged` (Android 16) reports a reader's
  field. The iPhone's was there up to 3.6 s before its SELECT, but any reader sets it off, so it's only
  good for a hint.
- Show the choice **on the cover** as soon as the iPhone connects (`/Hello` in the card role;
  before `/Exchange` in the reader role).
- **Show one prompt only.** After the kick ends, don't show a second, stale prompt in the activity.
- Both orders work: the Pixel user can tap before or after the iPhone's card arrives.

### 5.4 Never let one role end the other's link

Only applies when the reader role is on (debug builds; see 2.5).

When both roles run in one bump, a reader-side failure (e.g. the first mosey0 flap) must not
close Quick Share while the card side is still waiting for the iPhone's QUIC connection.

### 5.5 Expect the first flap

mosey0 often comes up, vanishes within ~100 ms, and returns ~1 s later with a new network id and a
new address. Re-bind, restart the listeners, and re-announce with the new AAAA. Don't treat the
first drop as failure.

### Observed end-to-end timeline (card role, a good run)

```
t=0.00  SELECT boop, ServerInfo swap, capabilities -> 6A88
t=0.1   cover up ("Connecting…")
t=1.1   iPhone re-selects and resumes        -> open Quick Share under the cover
t=2.3   mosey0 up (Network 138) ... gone at t=2.7 (flap)
t=3.7   mosey0 up again (Network 139), bound, listeners up, ANNOUNCING
t=3.9   POST /Discover (HTTPS)
t=4.6   QUIC handshake, /Hello, /Ask
t=5.1   /Exchange arrives with the iPhone's card; we wait for our user
t=6.5   user taps Share -> response with our card, acked 146 ms later
t=8.7   Quick Share closed; mosey0 gone ~1.5 s after, Wi-Fi back
```

---

## 6. Android platform requirements

### 6.1 Permissions and setup

| Need | Why |
|---|---|
| `NFC` | reader mode + HCE |
| `INTERNET`, `ACCESS_NETWORK_STATE` | sockets, network callbacks |
| `CHANGE_WIFI_MULTICAST_STATE` | mDNS multicast |
| `SYSTEM_ALERT_WINDOW` ("Display over other apps"), user-granted | cover over Quick Share, consent prompt, and the exemption from background-activity-launch blocking (6.2) |
| `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_CONNECTED_DEVICE` | if the engine runs in a `connectedDevice` foreground service; without them `startForeground()` is refused and the app is killed 5 s later |
| uid on `uids_allowed_on_restricted_networks` (adb, once per install) | to see and bind mosey0 |

Not needed: root, `WRITE_SECURE_SETTINGS`, NDEF tag emulation, any network beyond the phone-to-phone link.

### 6.2 Getting back in front

Android 14+ blocks **background activity launches**. Once Quick Share is in front, our app is in
the background and **can't bring itself back** (`Background activity launch blocked!`), so Quick
Share, mosey0 and the Wi-Fi outage stay until the user closes them. Apps holding
`SYSTEM_ALERT_WINDOW` are exempt, and with it the close works (`REORDER_TO_FRONT` on our launcher
intent). An untested alternative: launch Quick Share with `startActivityForResult` and close it
with `finishActivity(requestCode)`.

### 6.3 Other platform notes

- Quick Share must be **closed** at bump time (split screen counts). Otherwise Play services takes
  the NFC card slot and answers the bump itself.
- The Wi-Fi hotspot blocks the AWDL link.
- Edge-to-edge is on by default for targetSdk 35+, so handle window insets or content draws under
  the action bar.

---

## 7. Identity

One identity per install, generated on the device. namedrop-re used scripts on a computer:

- **P-256 key pair** → SPKI (91 B) is SNAP key 1, and the TLS cert is self-signed with the same key.
  Keep the private key in the Android Keystore if the TLS stack can use it, otherwise in app-private storage.
- **Ed25519 key** → only to fill ServerInfo key 3.4 (64-byte signature). What it should sign is
  unknown and nothing verifies it. namedrop-re signs `SPKI || UUID || token`.
- **Token** (6 random bytes) for key 3.3.
- **Listener UUID** (v4): fresh per bump is fine. It must match the mDNS instance for that bump.
- The cert's SAN can name a fixed UUID: iOS doesn't check it (there's no SNI).

---

## 8. Open questions

- **Can an unrooted Pixel read an iPhone at all?** With flag `0x1000` its poll finds no tags; without
  it and with a `00 FF` bias, the iPhone still read us (2.5). Unknown: other flag sets, longer
  reader windows, or whether iOS reads `00 FF` the way namedrop-re describes.
- Is `_airdrop._tcp` + `/Discover` needed for NameDrop, or only for classic AirDrop?
- Does the AirDrop ECP frame help, or does the NameDrop frame alone do it?
- Meanings of ServerInfo key 3.3 (token), 3.4 (what's signed), redirect key 1 (719/723), and the
  ECP payload beyond its role comparison.
- Can the Quick Share kick happen with no visible sheet at all (for-result launch, smaller cover)?
- Which other Pixels behave the same (8a / 9 series; any other phone with mosey)?
- Can the one-time adb step be avoided on Android 17 (e.g. via Shizuku / wireless debugging),
  without granting `WRITE_SECURE_SETTINGS`?
