# Third-party libraries (LGPL-3.0)

The QUIC and HTTP/3 stack is built from these libraries by Peter Doornbosch, licensed under the
GNU Lesser General Public License v3 (see `COPYING.LESSER` and `COPYING` in each folder):

| Folder | Library | Version | Upstream source |
|---|---|---|---|
| `kwik/` | Kwik (QUIC) | 0.12.5 | `tech.kwik:kwik:0.12.5:sources` from Maven Central, sha1 `f1b8ad3843c598a0ed829afc9b1349bf7e1f5526` |
| `flupke/` | Flupke (HTTP/3) | 0.9.6 | `tech.kwik:flupke:0.9.6:sources` from Maven Central, sha1 `9082651b7ef43c63a9de635f36ee4c72f28d1517` |

Also used unmodified, as regular Maven dependencies: Agent15 4.0 (TLS 1.3) and QPACK 2.1 (both
LGPL-3.0), hkdf 2.0.0 (Apache-2.0), siphash 2.0.1 (Apache-2.0).

Kwik and Flupke are vendored as source because this app needs small changes to them. Every change
is LGPL-3.0, like the code it changes, is marked in the source with a `NameDrop patch (LGPL-3.0)`
comment, and is listed below. The unmodified sources are in the commit that added this folder, so
`git diff <that commit> -- third_party/` shows every change.

## Layout changes (no code changed)

- `module-info.java` removed from both (Android doesn't use Java modules).
- `version.properties` moved from `src/main/java` to `src/main/resources`.

## Patches

None yet.
