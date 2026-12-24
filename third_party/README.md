# Third-party libraries (LGPL-3.0)

The QUIC and HTTP/3 stack is built from these libraries by Peter Doornbosch, licensed under the
GNU Lesser General Public License v3 (see `COPYING.LESSER` and `COPYING` in each folder):

| Folder | Library | Version | Upstream source |
|---|---|---|---|
| `kwik/` | Kwik (QUIC) | 0.12.5 | `tech.kwik:kwik:0.12.5:sources` from Maven Central, sha1 `f1b8ad3843c598a0ed829afc9b1349bf7e1f5526` |
| `flupke/` | Flupke (HTTP/3) | 0.9.6 | `tech.kwik:flupke:0.9.6:sources` from Maven Central, sha1 `9082651b7ef43c63a9de635f36ee4c72f28d1517` |

Also used unmodified, as regular Maven dependencies: Agent15 4.0 (TLS 1.3) and QPACK 2.1 (both
LGPL-3.0), hkdf 2.0.0 (Apache-2.0), siphash 2.0.1 (MIT).

Their licenses ask for the texts to come with every copy of the app, so the APK carries them, with a
list of the libraries: `app/src/main/assets/licenses/` (`NOTICE.txt` is the list).

Kwik and Flupke are vendored as source because this app needs small changes to them. Every change
is LGPL-3.0, like the code it changes, is marked in the source with a `NameDrop patch (LGPL-3.0)`
comment, and is listed below. The unmodified sources are in the commit that added this folder, so
`git diff <that commit> -- third_party/` shows every change.

## Layout changes (no code changed)

- `module-info.java` removed from both (Android doesn't use Java modules).
- `version.properties` moved from `src/main/java` to `src/main/resources`.

## Patches

Each is marked in the source with `NameDrop patch (LGPL-3.0)`.

### Kwik

1. **Accept small Initial datagrams** (`server/impl/InitialPacketMinimumSizeFilter.java`). An
   iPhone sends its first Initial in a datagram of about 1040 bytes, below RFC 9000's 1200.
   The minimum is now 0. The limit guards against amplification on the open internet; this server
   only listens on a phone-to-phone link.
2. **Cap the probe-timeout backoff** (`recovery/RecoveryManager.java`). At most 2^3 times the
   base probe timeout, and no more than 2 s unless the base itself is longer. On the AWDL link,
   packets can stop for seconds, and unlimited doubling left a recovered path idle for 5-10 s.
3. **Advertise max_udp_payload_size 1350** (`server/impl/ServerConnectionImpl.java`), not 1500.
4. **No MemoryWatcher** (`server/impl/ServerConnectorImpl.java`, `util/MemoryWatcher.java`
   deleted). It uses `java.lang.management`, which Android doesn't have.

Not a source patch: Kwik's server drops a client whose first Initial carries fewer than 700 bytes
of CRYPTO data when the ClientHello continues in a second Initial (the iPhone's post-quantum key
share makes it span two). The app turns that check off with the system property
`tech.kwik.core.min-crypto-data-check=disabled`.

### Flupke

1. **Accept requests without :scheme / :authority / Host**
   (`server/impl/Http3ServerConnectionImpl.java`). iOS's AirDrop client sends only `:method` and
   `:path`; Flupke rejected every request, and the iPhone showed "Error Sharing".
2. **HTTP/3 client and WebTransport removed** (`Http3Client*`, `Http3ClientConnection*`,
   `Http3SingleConnectionClient`, `impl/Http3ClientConnectionImpl`, `impl/Http3ConnectionFactory`,
   `impl/Http3Response`, `impl/Http3SingleConnectionFactory`,
   `impl/InterfaceBoundDatagramSocketFactory`, `webtransport/`). They are built on the desktop
   JDK's `java.net.http` HTTP client, which Android doesn't have; this app only uses the server.
3. **`java.net.http.HttpHeaders` stand-in** (`java/net/http/HttpHeaders.java`, new). The server
   API uses this JDK class for headers; Android doesn't have it.

## Fonts

`inter/`: Inter, the app's typeface (SIL Open Font License 1.1, not LGPL). See `inter/README.md`.
