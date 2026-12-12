# Sharing tracks between devices ("Partager")

Status: **spec v1.3b, 2026-12-11** (v1.3 = Mael's feedback after testing, 21:49) (core implemented in `crates/cast/src/share`) — the reference every app implements against
(terminal app, Android, iOS/Flutter). A change to anything here goes through
the thread that owns this spec first; an app that has to deviate says so
there instead of improvising.

## Goal

Send tracks (and playlists) from one of your devices to another over the
local network, in both directions: phone → PC, PC → phone, phone → phone.
An iPhone can also ask a PC or an Android phone to download a link with
yt-dlp and send the track back ("relais").

Nobody can push a file onto a device without its owner's consent:

1. A device only talks to devices it was **paired** with, once, by typing a
   6-digit code shown on the other one (same SPAKE2 scheme as the broadcast).
2. Pairing a new device needs its owner's action: either they open
   **pairing mode** by hand (closes after 2 minutes or once paired), or
   they **accept a pairing request** sent from the other device. With
   pairing mode, the code it shows is typed on the other device; with a
   request (v1.3b, Mael 2026-12-11), both screens show the same 6-digit
   code and both owners confirm it matches, nothing is typed (like
   Bluetooth numeric comparison).
3. Every transfer is **accepted by the receiver** on screen, unless its owner
   ticked "Accepter automatiquement" for that paired device.

Out of scope for v1: browsing or pulling from the other device's library
(you always *push* what you chose), syncing whole libraries, Internet relay.

## Building blocks (crates/cast)

New module `crates/cast/src/share/` (public API `thigh_high_cast::share`),
next to the broadcast, reusing:

- the device **identity** (`Identity`, same key and fingerprint as the
  broadcast, same data folder);
- **TLS 1.3**, but here with **mutual authentication**: the connecting side
  also presents its self-signed certificate, so each side knows the other's
  fingerprint for sure (accept any key, check it signs the handshake, as
  `AnyKeyItHolds` already does for servers);
- the **SPAKE2 pairing** (`pairing.rs`), confirmations bound to the TLS
  exporter, a new code after 3 wrong ones, 1 s delay after a wrong one.

Paired devices are kept in `share-devices.txt` in the data folder, separate
from the broadcast's listeners (being allowed to listen ≠ being allowed to
send files). One line per device: fingerprint (hex), flags (hex, bit 0 =
auto-accept), name. Pairing is **mutual**: both sides store each other's
fingerprint, so either can then send to the other without a code.

## Discovery

mDNS service type **`_thighhigh-share._tcp`** (separate from the broadcast's
`_thighhigh._tcp`, so older apps don't list it). Instance name = device name.
TXT keys:

| key     | value                                                           |
|---------|-----------------------------------------------------------------|
| `v`     | `SHARE_PROTOCOL` (1)                                            |
| `id`    | first 16 hex digits of the fingerprint                          |
| `os`    | `android`, `ios` or `pc`                                        |
| `pair`  | `1` while in pairing mode                                       |
| `relay` | `1` if it can download links (Android always, PC if yt-dlp found)|

The PC uses `mdns-sd` (feature `mdns`), Android `NsdManager`, iOS
`NSNetService`/Bonjour via the Flutter plugin (needs
`NSLocalNetworkUsageDescription` and `NSBonjourServices` = `_thighhigh-share._tcp`
in Info.plist).

v1.3: the device picker (Envoyer vers…) lists **only paired devices**
that are visible (by `id`). Unpaired devices appear on the **Appareils**
screen only, under "À proximité" (every visible compatible device not yet
paired, `pair=1` or not), each with "Associer".

## When a device is reachable ("Recevoir")

Setting **Recevoir des morceaux**: `Désactivé` / `Mes appareils` (default).
While `Désactivé`, the device is **not announced** at all (nobody sees
it); a sender that still reaches it gets `Rejected(Disabled)`.

- Android: the receiver runs while the app process is alive (app open, or
  music playing in the background).
- Terminal app: while it runs.
- iOS: while the app is in the foreground (iOS suspends sockets otherwise).

**Pairing mode** ("Associer un appareil" button on the Appareils screen)
shows the 6-digit code big, announces `pair=1`, lasts 2 minutes, closes as
soon as one device paired. Outside pairing mode an unknown device is
rejected before any code exchange (`Rejected(NotPaired)`).

## Wire format

Inside TLS, same framing as the broadcast: 1 byte kind, 4-byte big-endian
length, payload; messages over 2 MiB are refused; strings and byte strings
carry a u32 length; file chunks are at most 512 KiB. Exact encoding:
`crates/cast/src/share/wire.rs`.

The side that connects is the **client**; the side that listens is the
**host**. The host is the receiver of a `Send`, the downloader of a `Relay`.

### Handshake

```
client → host  Hello { protocol: u16, name, os: u8, intent: Send|Relay, knows_you: bool }
host  → client one of:
               Welcome { name, os }                      paired both ways: go on
               NeedCode                                   pairing mode, type the code
               Rejected(reason)                           see below, then close
(pairing)      client Pair(spake) → host PairReply{spake, confirm} → client Confirm
               → host Welcome { name, os }   both sides store each other now
```

The host asks for the code if it doesn't know the client's fingerprint *or*
the client says `knows_you = false` (one side forgot the other): the pairing
is redone and both sides store again. If the host isn't in pairing mode it
answers `Rejected(NotPaired)` instead of `NeedCode` — except for
`intent = Pair` (v1.3b): code comparison, nothing typed —

```
host  → client PairCommit(sha256(Nh))
client → host  PairNonce(Nc)
host  → client PairReveal(Nh)          client checks it against the commit
both:  code = HMAC-SHA256(TLS exporter, "thigh-high share comparison v1" ‖ Nc ‖ Nh)
       → first 4 bytes mod 10^6, 6 digits
host shows "<Nom> veut s'associer" + code, [Refuser] [Associer] (60 s, one
request at a time, else Busy); client shows "Vérifie que <host> affiche ce
code" + code, [Annuler] [Confirmer] → sends PairOk
host  → client Welcome once both owners confirmed (both store each other),
               else Rejected(Declined) / Rejected(Timeout)
```

The commitment stops a device in the middle from grinding its keys until
both codes match. If the host happens to be in pairing mode, `Pair` gets
`NeedCode` instead (type the code it shows). A Pair connection ends after
`Welcome`; an already paired device gets `Welcome` at once.

`Rejected` reasons: `NotPaired`, `WrongCode`, `CodeChanged` (3 wrong codes,
new code shown), `Protocol` (other version), `Busy` (already in a transfer
or consent prompt), `Disabled` (Recevoir = Désactivé), `Declined` and
`Timeout` (pairing request refused / unanswered).

### Sending (`intent = Send`)

```
client → host  Offer { playlist: Option<String>, items: [Item] }
host  → client Answer { decision: Accepted|Declined|Timeout, items: [Have|Want] }
for each Want, in order:
client → host  Chunk { index, bytes }…  then  FileEnd { index, sha256 }
host  → client Stored { index, ok }      (ok = false: hash or write failed)
client → host  Done                      host adds the playlist, if any
either side    Cancel                    stops at once; the host deletes the partial file
```

`Item { file_name, title, artist, album, duration_ms, size, cover: Option<jpeg ≤ 64 KiB> }`.
At most 500 items per offer, 1 GiB per file; the offer message must stay
under 2 MiB (drop covers past the first ones if needed).

The host decides each item:
`Have` = already in its library (same file name and size, or same
title+artist+duration ±2 s) — not sent again; `Want` otherwise.

Consent: the host shows the prompt (or accepts at once for an auto-accept
device, or when every item is `Have`: nothing to receive, nothing to ask). It waits **60 s**, then answers `Timeout`. One prompt at a time:
a second offer meanwhile gets `Rejected(Busy)`.

Files are written to `<library>/.incoming/<name>.part`, checked against the
SHA-256, then moved into the library folder under a cleaned name (no path
separators or control characters, `name (2).ext` on clash). The file is kept
as is (tags, cover and format inside it); nothing is re-encoded. If the
offer has a playlist name, the received tracks (and the `Have` ones) are
added to a playlist of that name (compared case-insensitively), created
if missing.

Library folders: terminal `<Music>/thigh-high`; iOS the app's Documents
library; Android receives into a private inbox (`files/share-inbox`, as
the Music folder refuses `.part` files) and files each `Received` track
into `Music/thigh-high` through MediaStore, like a download. Duplicates
are found with `set_known`: same file name and size, or same
title + artist + duration.

### Relay (`intent = Relay`, from the iPhone mostly)

```
client → host  RelayRequest { url }
host  → client RelayStatus { state }  repeated:
               Waiting (consent prompt) → Downloading { percent } → Ready
               or Failed { message } / Declined / Timeout
then the host sends the result back on the same connection, roles swapped:
host  → client Offer {…}   client answers Answer{Accepted, Want…} without a prompt
               (it asked for it), then Chunk/FileEnd/Stored/Done as above
```

The downloaded file stays in the host's library too (it ran yt-dlp there).
Consent and auto-accept work exactly as for an offer. Keep-alive:
`RelayStatus` at least every 10 s while downloading.

## Rust API (what the bindings wrap)

Receiver: `share::Host::start(HostConfig { dir, name, os, library, relay })`,
then announce `port()` / `short_id()`. The app polls `poll_event()` /
`wait_event()` and gets `HostEvent`s:

| event | the app does |
|---|---|
| `Offer(o)` with `needs_answer` | show the prompt, then `answer(o.id, accept, always)` |
| `Offer(o)` without | show "réception de …" (auto-accepted device) |
| `PromptClosed{id}` | drop the prompt: timeout, or the sender cancelled/left |
| `Progress{id, progress}` | transfer screen (n/N, bytes) |
| `Received{id, index, path}` | add the file to the library index |
| `Finished{id, from, playlist, report, error, error_kind}` | result; add `report.paths` to `playlist` if any; show the text for `error_kind` (table below) |
| `Relay(ask)` with `needs_answer` | prompt "<Nom> te demande de télécharger <url>" → `answer` |
| `RelayDownload{id, url}` | run the downloader, `relay_progress(id, %)`, then `relay_done(id, Ok(Track)/Err(msg))` |
| `RelayFinished{id, error, error_kind}` | result (`failed` carries the downloader's message in `error`) |
| `Paired(device)` / `PairingClosed` | pairing mode UI |
| `PairRequest{id, name, os, code}` | prompt "<Nom> veut s'associer à cet appareil" with the code to compare → `answer(id, accept, _)`; then `Paired` or `PromptClosed` |

Other calls: `open_pairing() -> code`, `pairing() -> (code, time left)`
(the code changes after 3 wrong ones), `close_pairing()`, `devices()`,
`set_auto_accept(id, on)`, `forget(id)`, `set_enabled(on)`,
`set_relay(on)` (e.g. once yt-dlp is found), `set_known(Vec<KnownTrack>)` (library index, to spot duplicates by tags),
`cancel(id)`, `stop()`.

Sender: `share::connect_any(dir, addrs, name, os, Intent::Send|Relay|Pair)` →
`Connected::Ready(Link)`, `Connected::NeedsCode(Pending)` → `pending.pair(code)`,
or (Pair) `Connected::Compare(Comparison)` → show `comparison.code()`,
then `comparison.confirm()` (waits for the other owner) or `closer()`;
poll `comparison.ended()` while the code is shown, to say "%s a refusé
l'association." (or timeout / left) before this owner confirms.
Then `link.send(playlist, &[Track], progress, cancelled) -> Report` or
`link.relay(url, library, known, status, progress, cancelled) -> Report`.
Blocking: run on a worker thread; `closer()` (a `share::Closer`) stops it
from another thread. Without a running host: `share::devices(dir)`,
`share::set_auto_accept(dir, id, on)`, `share::forget(dir, id)`.
Errors (`Error::kind()`): `not_paired`, `wrong_code`, `code_changed`,
`busy`, `disabled`, `declined`, `timeout`, `cancelled`, `failed` (relay,
with the downloader's message), `too_large`, `protocol`, `io`. Their
French `Display` texts are the ones to show.

PC discovery: `share::discovery::{Announcement, Browser}` (feature `mdns`);
`Announcement::set_pairing(bool)` when pairing mode opens/closes.

## Screens (mockups on the Design canvas before any code)

Languages: Android and iOS in French. The terminal app stays in English
like the rest of it; the designer's final text list gives the English
string next to each French one.

Every app gets the same five pieces; each follows its own current look
(Android classic/painterly + light/dark, iOS adaptation, terminal dialogs):

1. **Envoyer vers…** — device picker sheet, opened from a track's menu,
   a multi-selection, or a playlist's menu ("Envoyer la playlist").
   Plus the **selection mode** itself (see Entry points). Lists
   paired visible devices only (name, os icon, "Par défaut" on the
   default device; **no** "accepte automatiquement" badge: the sender
   only knows its own setting), then a row "Associer un appareil…" that
   opens Appareils. No pairing happens in this sheet (v1.3).
2. **Code d'association** — on the requesting device: 6-digit entry
   (same as the broadcast's); on the other one: the big code + countdown
   (pairing mode, opened by hand or by accepting a request).
3. **Demande de réception** — on the receiver: "<Nom> veut t'envoyer
   N morceaux (taille)", first covers/titles, playlist name if any,
   [Refuser] [Accepter], countdown 60 s, checkbox "Toujours accepter de
   cet appareil". Android also as a notification with the two actions when
   the app is in the background.
4. **Transfert** — progress on both sides: current title, n/N, bytes,
   Annuler; result "12 reçus, 3 déjà présents".
5. **Appareils** (in Settings, next to Diffusion) — the one place for
   pairing (v1.3): Recevoir des morceaux (Désactivé / Mes appareils);
   "Mes appareils" (paired: per-device "Accepter automatiquement",
   "Appareil par défaut", "Oublier"); "À proximité" (visible unpaired
   devices). "Associer" on a nearby device offers two ways: **"Envoyer
   une demande"** (both screens show the same code: here "Vérifie que
   <Nom> affiche ce code" [Annuler] [Confirmer]; there the request with
   the code, [Refuser] [Associer]; paired once both confirmed) or **"J'ai
   un code"** (the other device already shows its code in
   pairing mode; type it). And "Afficher mon code" opens pairing mode on
   this device (the former "Associer un appareil" button).
6. **Demande d'association** — on the receiving side of a request:
   "<Nom> (Android/iPhone/PC) veut s'associer à cet appareil", the big
   6-digit code, "Vérifie que le même code s'affiche sur <Nom>", 60 s,
   [Refuser] [Associer]. No separate code screen.
7. **Envoi rapide** (v1.3, Android and iOS) — see below.

iOS also wires its two "bientôt" places: "Synchroniser avec le PC" becomes
"Échanger avec un appareil" (opens Appareils/Envoyer vers), and the relay
box in Ajouter lets you pick a relay device (`relay=1`) and shows
`RelayStatus`.

Entry points v1 (Mael, 2026-12-10: every app can select any tracks and
send them together, wherever they come from):

- **Multi-selection** on every app, in "Tout" and inside a playlist
  (also with an active filter). Android and iOS (Mael, 2026-12-10): a
  **long-press on a track** starts selection mode, no "Sélectionner"
  button or menu entry; then tap to add or remove tracks. Android: top bar
  ✕, "N sélectionnés", "Tout sélectionner", bottom button "Envoyer vers…
  (N)". iOS: "Tout" and "OK" in the navigation bar, checked circles,
  bottom bar "Envoyer vers… (N)". A selection is sent without a playlist
  name.
- Track menu: "Envoyer vers…" (that track alone).
- Playlist menu: "Envoyer la playlist" on Android **and iOS**; only this
  one sends the playlist name.
- Terminal app (English, no playlists): `m` marks / unmarks the selected
  track (a mark shown in the list, count in the footer), `e` sends the
  marked tracks, or the selected one if none is marked, `E` sends every
  track shown (filtered list), `M` clears the marks. The cast menu (`c`)
  gets "Devices" (`a`); prompts are modal dialogs with `y`/`n`. A received
  playlist name is ignored there.

**Envoi rapide** (Mael, v1.3): swiping a track row **left → right**
(the opposite of the right → left swipe that removes) sends that track at
once to the **default device**, in "Tout" and in a playlist (not in
selection mode, not in À suivre). The default device is the last device
you sent to (any way of sending), kept per app; it can also be set on
Appareils. If there is none, or it isn't visible now, the Envoyer vers…
sheet opens; the device picked becomes the default. The row springs
back, nothing else opens; an ephemeral snackbar/toast follows the send:
"Envoi à %s…" → "Envoyé à %s" (or "%s : déjà présent", or the error text
of the table below), never a modal. Waiting for the other side's consent
shows "En attente de l'accord de %s…" in the same snackbar. Terminal
app: `e` on the selected (or marked) tracks sends straight to the default
device the same way (asks once with Send to… if there's none); `E` and
Send to… still let you pick another one; `d` on Devices sets the default.

Arbitrated from the v1.3 mockups (canvas "14 · Partage v1.3"): the swipe
sends past a threshold (mirror of delete), background in the primary
colour with the send icon and the default device's name; from a swipe
with no default, Envoyer vers… adds "L'appareil choisi recevra aussi les
prochains glissés vers la droite."; snackbars "« %titre » envoyé à %s",
waiting with [Annuler], "Déjà sur %s", received with [Voir]; Android
gets an M3 Snackbar above the mini player (new SnackbarHost), iOS its
toast(); "★ Par défaut" badge; a nearby device in pairing mode is
subtitled "affiche un code"; the Associer choice is a bottom sheet
(Android) / CupertinoActionSheet (iOS); playlist hint "…vers la gauche
pour le retirer, vers la droite pour l'envoyer". Terminal Devices keys:
Space auto-accept, `d` default, `o` forget, `p` pair (then `r` request /
`c` code), `n` show my code; feedback in the bottom-right toast ("Sent to
%s: %title"); Send to says "The device you pick becomes the default for e."

Arbitrated from the iOS v1.3 build (apply on every app): "Envoyer une
demande" and "J'ai un code" both connect with `Intent::Pair` (the core
answers NeedCode if the other shows its code, else Compare); "Connexion à
%s…" while connecting; the device that tapped Associer shows "En attente
de %s…" until the other confirms, then "Associé à %s" (toast); the
"Afficher mon code" sheet says "Sur l'autre appareil, ouvre Appareils,
touche Associer à côté de « %s », puis J'ai un code, et tape ce code :";
a transfer accepted by hand also continues as a notice ("Réception de
%s… n/N" [Annuler], then "Reçu de %s : N morceaux" [Voir], N = received +
already there), the prompt closes on Accepter — no transfer sheet any
more. If the requester cancels or lets it expire after this side tapped
Associer: "%s n'a pas confirmé l'association." (terminal "%s didn't confirm
the pairing."); a refusal reads "%s a refusé l'association." (terminal "%s
declined the pairing."). While Recevoir = Désactivé, every pairing action
(Afficher mon code, Associer on a nearby device) is greyed out. Discovery
starts with the app, not at the first send.
From the Android v1.3 build (all apps): "La réception depuis %s a
échoué." (terminal "Receiving from %s failed.") when nothing was received
and `Finished` has an error; the quick-send notice switches to "En
attente de l'accord de %s…" after 1.5 s without progress (no explicit
signal); the swipe also works in Favoris (it is a playlist).

**Never block on receiving** (v1.3, after Mael's test of the terminal
app): host events are polled all the time, whatever screen is open;
auto-accepted transfers and their results never open anything modal —
they show as a short notification (snackbar / toast / a line in the
terminal's footer for a few seconds) and the app stays usable, sending
included, while a transfer runs. Only a consent prompt (offer, relay or
pairing request) takes the foreground, and it closes by itself after 60 s.

Extra texts (Android, to reuse on iOS): sender done "Envoyé à %s" +
"%d envoyés, %d déjà présents"; receiver during transfer "Réception de
%s"; sender waiting "En attente de l'accord de %s"; picker "Recherche des
appareils sur le Wi-Fi…", Appareils empty "Aucun appareil associé pour
l'instant.". "Associer un appareil" is disabled while Recevoir =
Désactivé. Android is not a relay client (that's the iPhone's role).

Relay prompt on the host: "Demande de téléchargement" / "%s te demande de
télécharger :" + URL / "Le morceau lui est renvoyé une fois téléchargé."
(terminal: "Download request" / "%s asks you to download" / "The track is
sent back once downloaded.").

Texts: `share-strings.md` (from the mockups, validated here) is the list
every app uses, French and English. The sender's error messages name the
other device; map `Error::kind()` to them (the core's own French `Display`
is only a fallback):

| kind | French | English (terminal) |
|---|---|---|
| `not_paired` | %s ne te connaît pas : ouvre Associer un appareil dessus, puis réessaie. | %s doesn't know you: open Pair a device on it, then try again. |
| `wrong_code` | Code incorrect. | Wrong code. |
| `code_changed` | Trop d'essais : un nouveau code est affiché sur %s. | Too many tries: a new code is shown on %s. |
| `busy` | %s est déjà en train de recevoir. Réessaie dans un moment. | %s is already receiving. Try again in a moment. |
| `disabled` | %s ne reçoit pas de morceaux. | %s doesn't receive tracks. |
| `declined` | %s a refusé. (pairing request: « %s a refusé l'association. ») | %s declined. |
| `timeout` | %s n'a pas répondu. | %s didn't answer. |
| `cancelled` | Envoi annulé. | Sending cancelled. |
| `failed` | Échec du téléchargement : %s | Download failed: %s |
| `too_large` | Trop de morceaux (500 au plus) ou fichier trop gros. | Too many tracks (500 at most) or file too big. |
| `io` | %s n'est plus joignable. Vérifie que vous êtes sur le même Wi-Fi. | Can't reach %s. Check you're on the same Wi-Fi. |
| `protocol` | %s a une version incompatible : mets les deux applis à jour. | %s runs an incompatible version: update both apps. |

## Ownership and coordination

- The share thread owns this spec and `crates/cast/src/share/`
  (protocol, stores, client/host, tests) and arbitrates deviations.
- App threads (Android, iOS, terminal) only add their bindings
  (JNI in `crates/android`, frb in `crates/flutter`) and UI, implement
  against this file, and report any gap here before working around it.
- Each thread works in its own git worktree; never delete or replace the
  terminal app or `mobile/android`.
