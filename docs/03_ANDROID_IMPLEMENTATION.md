# Phase 2: Android app (on-device only)

**Prerequisites:** Phase 1 Done (`05_AGENT_RULES.md`). `rf_bot` behavior frozen; desktop GUI is reference UX.

**Not in scope:** Google Play, backend server, remote PC control.

---

## Stack (recommended)

| Layer | Choice |
|-------|--------|
| UI | Jetpack Compose |
| Core | Kotlin port of `rf_bot` (not embedded Python) |
| HTTP | OkHttp or Ktor Client |
| SignalR | JVM SignalR client or port `rf_bot/signalr` wire format |
| Telegram auth | **TDLib** (or Telegram Client API) — **not** Telethon on device |
| Game token | Same `POST /api/auth/telegram` body `{ "initData": "..." }` |
| Background | **Foreground Service** + persistent notification |
| Storage | app internal storage — same JSON filenames as desktop |
| Secrets | EncryptedSharedPreferences / DataStore for token; never log JWT |

---

## Module structure (Gradle)

```
:app          # Compose, Service, notifications, AuthPrompt UI
:core         # port of rf_bot (http, signalr, game, engine)
:telegram     # TDLib wrapper, initData extraction
```

Mirror the Python packages below. `gui_desktop` stays desktop-only.

| Python | Kotlin (suggested) |
|--------|---------------------|
| `rf_bot/persistence/paths.py` | `core.persistence.Paths` |
| `rf_bot/persistence/atomic_json.py` | `core.persistence.AtomicJson` |
| `rf_bot/http/client.py` | `core.http.GameClient` |
| `rf_bot/http/errors.py` | `core.http.ApiError` |
| `rf_bot/signalr/feed.py` | `core.signalr.BossRoomFeed` |
| `rf_bot/engine/controller.py` | `core.engine.EngineController` |
| `rf_bot/engine/events.py` | `core.engine.BotEvent` + `SharedFlow` |
| `rf_bot/engine/live_settings.py` | `core.engine.LiveSettings` |
| `rf_bot/engine/format.py` | `core.engine.Format` |
| `rf_bot/engine/loops/boss_loop.py` | `core.engine.BossLoop` |
| `rf_bot/engine/loops/side_effects.py` | `core.engine.SideEffects` |
| `rf_bot/game/drops_db.py` | `core.game.DropsDb` |
| `rf_bot/game/battles.py` | `core.game.Battles` |
| `rf_bot/game/bosses.py` | `core.game.Bosses` |
| `rf_bot/game/medkits.py` | `core.game.Medkits` |
| `rf_bot/game/works.py` | `core.game.Works` |
| `rf_bot/game/friends.py` | `core.game.Friends` |
| `rf_bot/game/gear.py` | `core.game.Gear` |
| `rf_bot/game/casino.py` | `core.game.Casino` |
| `rf_bot/game/mutagens.py` | `core.game.Mutagens` |
| `rf_bot/game/scan.py` | `core.game.Scan` |
| `rf_bot/config/loader.py` | `core.config.ConfigRepository` |
| `rf_bot/auth/facade.py` | `core.auth.TokenProvider` |
| `rf_bot/auth/telegram.py` | `telegram.AuthRepository` (TDLib, not Telethon) |
| `rf_bot/logging/sinks.py` | `core.logging.LogRouter` |
| `rf_bot/util/time.py` | `core.util.GameTime` (`parseUtc`, `newOperationId`) |
| `rf_bot/util/numbers.py` | `core.util.Numbers` |
| `rf_bot/runtime.py` | worker-thread state held by the service, not a process global |
| `gui_desktop/prompts.py` | `app` Compose dialog implementing `AuthPrompt` |

`Client.request`, `fight`, `run_session`, and `BossRoomFeed` run on the worker thread only. The UI reads snapshots and events.

---

## Implementation order (Kotlin)

Same order as refactor Phase D + E:

1. `paths` + JSON load/save (atomic write pattern)
2. HTTP client + 401 → renew via `TokenProvider`
3. SignalR feed — unit test with captured frames
4. Boss loop + `EngineController` + Foreground Service
5. Tabs/features: Works → Friends → Gear → Stats/Drops → Casino/Mutagens

**MVP APK:** Telegram login, boss tab, main log, start/stop service.

---

## Telegram on Android

1. User enters `api_id`, `api_hash`, phone (once) — store like `telegram.json`
2. TDLib session → open mini app WebView equivalent → obtain signed `initData` with `hash=`
3. `exchange_init_data` — port logic from `telegram_auth.py` (`init_data_from_url`, `exchange_init_data`)
4. Persist session like `telegram.session` (TDLib own format — **do not** share file with desktop Telethon session)

Desktop `telegram.session` is **not** portable to TDLib; expect re-login on phone.

Telethon (`requirements.txt`) is desktop-only. Android obtains `initData` through TDLib and posts the same `{ "initData": "..." }` body to `POST /api/auth/telegram`. Port `init_data_from_url` and `exchange_init_data` from `rf_bot/auth/telegram.py`. Do not log the token, initData, api hash, or session bytes. `TokenRenewed` carries `expires_at` only; the client re-reads the token file.

---

## JSON files (keys only)

Same filenames as desktop. On the desktop they live in `data/` (`boss_drops.json`, `works.json`, `friends.json`, `gear.json`). `boss_clicker.json`, `token.txt`, and `telegram.json` stay beside the program. On Android, app internal storage. Values of `token.txt`, `telegram.json`, and session files are secrets.

`boss_clicker.json`: `bosses[].name|stop|approach|invite`, `accept_from`, `accept_from_invite`, `befriend`, `show_online`, `extra_delay_ms`, `invite_poll_seconds`, `invite_wait_seconds`, `work_ids`, `upgrade_weapons`, `upgrade_pets`, `cleanup_clans`, `cleanup_min_level`, `befriend_clans`, `befriend_min_level`, `medkits.use|buy|buy_quantity|prevent_death|type`, `casino.enabled|plays`, `mutagens.enabled|targets` (keys `I A X F S Z W`).

`boss_drops.json`: `updatedAt`, `bosses[].id|name|nameEn|floor|floorNumber|blockCode|blockName|killCount|playerLevel|rewardUntilLevel|isRewardEligible|remaining|unlocked[].entityId|name|type`.

`works.json`: `updatedAt`, `works[].id|title|floor|floorNumber|blockCode|blockName|cycles`. Work id is `(floorNumber - 1) * 3 + segment` (floor 5 segment 1 → 13).

`gear.json`: `updatedAt`, `weapons[]` and `pets[]` with `id`, `name`, `level`, `max_level`, `cost`, `equipped`.

`friends.json`: `updatedAt`, `selfId`, `selfClan`, `clanmates`, `clans[].clanId|name|rank|tag`, `friends[].playerId|nickname|username|level|clanId|clanName|clanTag|scanned`.

`telegram.json`: `api_id`, `api_hash`, `phone`, optional `bot`.

`token.txt`: one line, the game access token.

Writes go through the atomic temp-file replace. A denied replace is logged and skipped; the next save retries.

## Wire conventions

`operationId` is `prefix-<uuid4>`, or a bare uuid when the prefix is empty (upgrade, repair, invites, mutagen craft, medkit buy).

| Prefix | Call |
|--------|------|
| `boss-start` | start a solo battle |
| `work-<workId>-task-<taskId>` | one work task |
| `combat-attack` | attack |
| `combat-item-use` | medkit use |
| `dice-collect` / `dice-start` / `dice-reroll` | casino |

SignalR JSON records are separated by `0x1e`. Handshake is `{"protocol":"json","version":1}`. `boss.room.settled` ends the fight. `boss.room.state` ends it once `status` is no longer `active`.

`parse_utc` reads `*Utc` strings (`Z` or an offset, fractional seconds trimmed to 6 digits) into aware UTC.

---

## Foreground service requirements

- Notification channel: “Bot running” (required for long boss queue)
- `START_STICKY` / restart policy documented
- Stop action on notification → `EngineController.stop()`
- Handle Doze: document battery optimization exemption for user (personal APK)
- Network: reconnect SignalR on connectivity change

Worker thread rules must match `rf_bot` (document in `core` KDoc).

---

## Build & distribution

- Debug APK for sideload (`assembleDebug`)
- Release: local keystore; min SDK per target devices (26+ typical)
- No Play policy work; user accepts game ToS risk

---

## Parity verification

Run `04_QA_CHECKLIST.md` on physical device (aggressive OEM battery saver if available).

Compare logs with desktop run on same `boss_clicker.json` (export config to phone).
