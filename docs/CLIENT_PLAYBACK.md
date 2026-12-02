# Design note: client playback mode

Status: **proposed** — design only, no code yet. Phase 1 is the Hymn module; the shape is
deliberately generic so other modules can adopt it later.

## Why

The desktop is already a server on the LAN: `:server`'s `CompanionServer` serves HTTP + WebSocket
(`docs/SHOW_CONTROL.md`), the mobile companion app and any browser talk to it, and it already
publishes the song/Bible/schedule/presentation/picture catalogues, broadcasts live state, gates
devices by permission and asks the operator before an approved change. A client can already `select_song`,
`select_song_section`, `select_slide`, `take`, `clear`, and step `next_slide`/`previous_slide`.

What is missing is a **controller role**: today a client fires one action at a time, and the desktop
stays the source of truth for *what is playing*. There is no notion of "this device is running the
show", and — for the new Hymn module — no way for a client to even see the hymnbook, pick a hymn,
start it, or step its pages:

- The Hymn library is desktop-only (`:hymn`'s `HymnLibrary` scans the configured folders into
  `HymnItem`s). Nothing about it reaches the server, so a phone cannot list or choose a hymn.
- A hymn goes live as slides (`HymnSlidePane.hymnGoLiveAtSlide` → `Presenting.PRESENTATION` +
  `setLiveSlide`), but only the desktop can start it. A client cannot start or stop it.
- Hymn audio (`HymnViewModel`'s piano/vocal player) is desktop-only; a client cannot play/pause it.

This note proposes a "client playback mode": a trusted client, when playback mode is on, drives the
Hymn module — list/search hymns, choose one, play it (slides, optionally audio), and page next/prev
— with the desktop still authoritative and the operator able to take over at any time.

## The model

### A live hymn is a presentation slide

A hymn is already modelled as a `ScheduleItem.PresentationItem` with `fileType = "images"` and
`hymnNumber = <folder name>` (`:hymn`'s `hymnPresentationRow`), and `hymnGoLiveAtSlide` puts it up
through the same `Presenting.PRESENTATION` path as any deck. Two consequences:

- **Paging a live hymn is already served** by the existing `next_slide` / `previous_slide` WebSocket
  commands (`onNextSlide` / `onPreviousSlide` → the shared `PresentationViewModel.nextSlide()` /
  `previousSlide()`), which page whatever presentation is live — a hymn included. No new paging
  command is needed; the client pages a hymn exactly as it pages a deck.
- **The live hymn is already announced** through the presentation live feed
  (`WS_EVENT_PRESENTATION_SLIDE_CHANGED`), so a client already sees which hymn and which page are up.

So the genuinely new surface is small: **a hymn catalogue** the client can browse, and **start/stop
+ audio transport** commands that drive the Hymn module. Paging and live-state are reused as-is.

### Playback mode

A new setting, kept like `PresentationRemoteSettings` (`:settings`), synced to the server:

```kotlin
@Serializable
data class ClientPlaybackSettings(
    val enabled: Boolean = false,          // the "client playback mode" switch
    val module: String = MODULE_HYMN,      // which module the client may drive (phase 1: hymn)
)
```

- **Off (default)**: today's behaviour — a client uses the existing per-action permissions
  (`CONTROL_OUTPUT`, `GO_LIVE`, …) unchanged. Nothing new is exposed.
- **On**: a device granted the playback permission may drive the chosen module. The desktop shows a
  "playback session" indicator (which device, which module), and the operator can end it at any time.

Playback mode is **device-scoped**: it turns the *capability* on for trusted devices, and the
operator keeps a single **active controller** (one device id). A second device asking to take over
is refused with `reason = "playback_busy"` until the operator switches, disconnects, or the active
controller times out. One controller keeps the desktop and the client from fighting.

### New permission

`DevicePermission.CONTROL_PLAYBACK`, default **on** for every trusted device (the permission model
starts everything on — see `DevicePermissions`). A device may drive playback only when
`ClientPlaybackSettings.enabled` **and** `permits(id, CONTROL_PLAYBACK)`. Devices without it keep
today's per-action permissions; nothing regresses.

## The protocol

All of it rides the existing `CompanionServer` — the same HTTP routes, the same `/ws` socket, the
same API key, device id, role and permission checks (`WebSocketCommands.kt`, `DevicePermissions.kt`).
No second server, no new transport.

### REST (new)

| Endpoint | Does |
|---|---|
| `GET /api/hymns?query=&songbook=` | The hymn catalogue: `{ total, hymns: [{ number, title, slideCount, hasPiano, hasVocal }] }` — number/title from `HymnLibrary`, counts and audio presence from the scan. |
| `POST /api/hymns/{number}/play` | `{ "audio": "none" \| "piano" \| "vocal" }` — select the hymn, load its folder, go live on slide 0, optionally start audio. |
| `POST /api/hymns/{number}/select` | Prepare the hymn on the Hymn tab (select, load folder) **without** going live — the Preview-ready step. |
| `POST /api/hymns/{number}/audio` | `{ "command": "play" \| "pause" \| "stop" \| "seek", "positionMs"?: number }` — drive the loaded track. |
| `POST /api/hymns/{number}/stop` | Take the hymn off screen and stop its audio. |

### WebSocket (new command types, mirrored in `Constants`)

| Command | Payload | Desktop flow |
|---|---|---|
| `hymn_select` | `{ "number" }` | `onHymnSelect` |
| `hymn_play` | `{ "number", "audio" }` | `onHymnPlay` |
| `hymn_audio` | `{ "command", "positionMs"? }` | `onHymnAudio` |
| `hymn_stop` | `{}` | `onHymnStop` |

Paging uses the **existing** `next_slide` / `previous_slide`; live state uses the **existing**
`presentation_slide_changed`.

### Events (new)

- `hymns_updated` — a **signal** (empty payload, like `songs_updated` for phones): re-fetch
  `GET /api/hymns`. Sent when the library is pushed or rescanned.
- `playback_changed` — `{ "deviceId", "module", "hymnNumber", "slideIndex", "slideTotal",
  "audio": "none"\|"piano"\|"vocal", "audioState": "idle"\|"playing"\|"paused" }` — the desktop's
  authoritative playback state, so every client and the operator's UI stay in step.

## Desktop wiring

The desktop keeps owning the Hymn module; the server only relays intent.

1. **Library feed.** Wherever the app already rescans the Hymn library (`HymnViewModel.configure` /
   `rescan`), push the result to the server (`server.updateHymns(list)`), and the server broadcasts
   `hymns_updated`. Kept as a `StateFlow<HymnCatalog>` like `_catalog`/`_songs`.
2. **A `PlaybackWiring`** in `MainWindowWiring` collects `onHymnSelect` / `onHymnPlay` /
   `onHymnAudio` / `onHymnStop` and calls the Hymn module's own state:
   - `select`: `hymnViewModel.select(hymn)` + load the hymn's image folder into the shared
     `PresentationViewModel` (the same `loadImageFolder` the tab uses), **no** go-live.
   - `play`: `select`, load the folder, then `hymnGoLiveAtSlide(0)` (or the presenter call it wraps);
     start audio (`playPiano` / `playVocal`) when `audio != "none"`.
   - `audio`: `playAudio` / `pauseAudio` / `stopAudio` / `seekAudioTo` on `HymnViewModel`.
   - `stop`: `stopAudio()` + clear the presentation layer (the operator's Clear for the hymn).
3. **Live state.** The existing `presentation_slide_changed` already carries hymn + page; extend it
   (or the new `playback_changed`) with `hymnNumber` and audio state so a client can show "hymn 129,
   page 3, playing".
4. **Operator take-over.** Any operator action in the Hymn tab (Go Live, next/prev, audio) is simply
   the desktop being the source of truth; it keeps broadcasting. The playback session indicator is
   dismissed when the operator touches the module.

## Security and conflicts

- **Gate**: `ClientPlaybackSettings.enabled` + `permits(deviceId, CONTROL_PLAYBACK)` (device not
  blocked, permission not denied). Commands that violate it are acked `ok=false`,
  `reason="not_permitted"` / `"playback_disabled"`, exactly like today's `refusedByPermission`.
- **Single active controller**: only one device drives at a time; a second is refused
  (`playback_busy`). The active controller is cleared on disconnect, on operator take-over, on
  playback mode off, or after a session timeout.
- **API key / CORS / device id**: unchanged — the existing handshake and headers already apply.
- **Approval**: `hymn_play` is an instant output change (`CONTROL_PLAYBACK`, like `select_song` /
  `take`); it does **not** go through `PendingRemoteRequest` approval, because the device is already
  trusted to control output. The operator can always take over.

## Migration

1. **Settings**: `ClientPlaybackSettings` + the "client playback mode" switch and module picker
   (default Hymn), a settings row in the Projection/Remote section, synced to the server like
   `updatePresentationRemoteSettings`.
2. **Server**: `updateHymns`, the catalogue routes, the four hymn command flows, `hymns_updated` /
   `playback_changed`, `CONTROL_PLAYBACK` in `DevicePermissions`, and the WS/REST command branches
   (plus `Constants` command/endpoint names).
3. **Desktop**: push the library, add `PlaybackWiring`, route hymn commands to the Hymn module,
   publish `playback_changed`.
4. **Client (companion app / web)**: a Hymn browse screen (list + search) and the play / page /
   audio controls, driven by `GET /api/hymns` and the WS commands.
5. **Tests**: `CompanionServerHymnTest` (catalogue + each command + permission/busy refusals),
   `DevicePermissions` update, `PlaybackWiring` desktop test, settings serialization test.
6. **Docs**: this note, and `docs/SHOW_CONTROL.md`'s action table if the commands are folded into
   the `Action` vocabulary.

Each step is shippable on its own; the mode is off by default, so nothing changes until an operator
turns it on.

## Decisions (proposed — confirm or change at review)

1. **Reuse the existing `CompanionServer` and its WS/REST protocol** rather than a second server or
   transport; a live hymn already lives on the `PRESENTATION` path, so paging and live state are
   reused, and only the hymn catalogue + start/stop/audio surface is new.
2. **Playback mode is a global switch plus a per-device permission** (`CONTROL_PLAYBACK`, default
   on) and a **single active controller**, not a free-for-all.
3. **`hymn_play` goes live immediately** (slide 0, optional audio) as an instant output change — it
   does not queue for operator approval; `hymn_select` prepares on the Hymn tab without going live.
4. **The client chooses audio** (`none` / `piano` / `vocal`) per play; the desktop's own audio
   settings (device, volume) still apply.
5. **The catalogue carries counts and audio presence only** — the client controls the desktop's
   projection and does not need to render hymn slides. A thumbnail/bytes endpoint
   (`GET /api/hymns/{number}/slides/{i}`) is deferred to phase 2 (mirroring/lyrics on the client).

## Open questions

1. **Single controller vs last-write-wins**: is one active device the right model, or should the
   newest client win? (Recommend: single, with operator control.)
2. **Web client scope**: the same WS + REST serves a browser page too. Is a minimal hosted Hymn
   page in phase 1, or only the mobile app? (Recommend: protocol first, page later.)
3. **Audio on `play`**: should a hymn start audio by default (the tab's Piano/Vocal buttons), or
   always start silent and let the client press play? (Recommend: client chooses; default `none`.)
4. **Should `hymn_select` also Preview** (the Preview bus) so Take is the client's second tap, or is
   select/prepare enough? (Recommend: prepare only in phase 1.)
5. **Operator takeover semantics**: should the operator's touch end the session, or just take
   momentary control and hand it back? (Recommend: end the session — the operator is the authority.)
