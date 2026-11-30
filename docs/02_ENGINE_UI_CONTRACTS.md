# Engine ↔ UI contracts (implement before large moves)

> **Архив (Python / `rf_bot`).** В Android репозитории граница UI↔движок — `BossViewModel` + `EngineBridge` + `BotEngine`. См. `03_ANDROID_IMPLEMENTATION.md`.

Define in `rf_bot/engine/` first, then migrate logic behind these APIs.  
Android ViewModel will mirror the same surface.

---

## `EngineController` (`rf_bot/engine/controller.py`)

One instance per app session.

| API | Purpose |
|-----|---------|
| `start(mode: RunMode)` | Start worker thread(s) |
| `stop(reason=None)` | Cooperative stop (`BotStopped` semantics) |
| `pause_after_fault()` | Same as today after HTTP 500 / read timeout |
| `is_running` | UI button state |
| `snapshot_settings() -> SettingsSnapshot` | Thread-safe read of `LiveSettings` |
| `patch_settings(**kwargs)` | Live edits from UI while running |
| `run_one_shot(job: JobKind)` | Scan bosses/works, friend cleanup, gear scan — without full boss loop |

**`RunMode` (minimum):** `BOSS_LOOP` (+ `IDLE` if needed).

**`JobKind` (examples):** `SCAN_BOSSES`, `SCAN_WORKS`, `SCAN_GEAR`, `FRIEND_CLEANUP`, `FRIEND_INVITE_CLAN`, `REFRESH_STATS`.

---

## Event bus (`rf_bot/engine/events.py`)

Subscribers receive events from worker thread; **desktop adapter** must marshal to UI thread (`root.after(0, ...)`).  
`rf_bot` must not import Tkinter.

| Event | Fields |
|-------|--------|
| `LogLine` | `channel`: Main \| Battle \| Work \| Gear \| Friend \| Drop \| Casino \| Mutagen; `text` |
| `TokenRenewed` | optional `expires_at` |
| `AuthRequired` | `message` |
| `AuthFailed` | `message` |
| `BotStateChanged` | `running`, optional `reason` |
| `DbRevisionChanged` | `revision` (UI reloads lists) |
| `ProgressHint` | optional `kind`, `payload` |

**Subscribe:** `controller.subscribe(callback: Callable[[Event], None])`

**Acceptance (Phase E prep):** stub controller emits `LogLine`; desktop subscriber updates log widget.

---

## Auth facade (`rf_bot/auth/facade.py`)

Wraps `telegram_auth` (move implementation to `rf_bot/auth/telegram.py` when convenient).

```python
class AuthPrompt(Protocol):
    def __call__(self, title: str, text: str, secret: bool = False) -> str | None: ...
```

| Function | Behavior |
|----------|----------|
| `get_game_token(force=False) -> str` | Fresh token from file or renew |
| `renew_token(prompt: AuthPrompt \| None) -> str` | Telethon flow; `None` prompt → `NeedsTelegramLogin` |

**Desktop:** `gui_desktop/prompts.py` implements `AuthPrompt`.  
**Android later:** Compose/Activity implements same protocol.

**Client:** uses injected token provider calling facade — never opens dialogs.

---

## Logging (`rf_bot/logging/sinks.py`)

Replace module-level `log()`, `battle_log()`, etc. with:

- `LogRouter` — register sinks per channel
- Controller registers sink → forwards to event bus
- Default dev sink: stderr

Remove globals `LIVE` and log functions from `rf_bot` public surface; inject into controller.

---

## Paths & secrets (`rf_bot/persistence/paths.py`)

Single source for:

- `ROOT`, `DEFAULT_CONFIG`, `DEFAULT_DB`, `DEFAULT_WORKS`, `DEFAULT_GEAR`, `DEFAULT_FRIENDS`, `DEFAULT_TOKEN`, `FATAL_LOG`

**Never log:** full token, `initData`, session file contents.

---

## Android-oriented helpers (add during refactor)

| Helper | Why |
|--------|-----|
| `new_operation_id(prefix: str) -> str` | Port `boss-start-`, `work-` UUID rules |
| `extra_delay(bounds: tuple[float, float]) -> float` | Document jitter formula |
| UTC parsing for `*Utc` fields | One function in `rf_bot/util/time.py` |

Document in code which API calls are **worker-thread only**.
