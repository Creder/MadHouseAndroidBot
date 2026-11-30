# Phase 1: Python refactor (engine + GUI)

> **Архив.** Этот репозиторий содержит только Android (`android/`). План ниже — для исторического Python-рефакторинга, которого в репо нет. Актуальная документация: `00_OVERVIEW.md`, `03_ANDROID_IMPLEMENTATION.md`.

**Scope:** Split backend from Tkinter. Desktop app must behave identically.  
**Out of scope:** Kotlin, Gradle, Android UI.

## Import rule

- `rf_bot/**` must **never** import `tkinter`
- `gui_desktop/**` imports only public facades from `rf_bot.engine`, `rf_bot.config`, `rf_bot.auth`

Verify after each phase: `rg tkinter rf_bot` → empty.

---

## Phase A — Package skeleton

**Tasks**

1. Create `rf_bot/`, `gui_desktop/`, `tests/`
2. `rf_bot/persistence/paths.py` — `ROOT`, `DEFAULT_*`, `FATAL_LOG` (from `boss_clicker.py`)
3. Add `pytest` to dev deps; keep `telethon` in `requirements.txt`
4. `boss_clicker.py` unchanged behavior for now

**Done when:** `python boss_clicker.py` works; `pytest tests/` has import smoke test.

---

## Phase B — HTTP + config

**Extract to `rf_bot/`**

| Module | Contents |
|--------|----------|
| `http/client.py` | `Client`, token attach, 401 renew hooks |
| `http/errors.py` | `ApiError`, `auth_failed`, timeout helpers |
| `config/loader.py` | `load_config`, `load_bosses`, all `parse_*`, medkit/friend/casino parsers |
| `persistence/atomic_json.py` | `write_json_atomic`, `save_db`, `load_db`, related saves |

**`Client` requirements**

- Inject `token_provider: Callable[[], str]` and auth callbacks — **no** UI imports
- Keep `ALLOWED_PREFIXES`, timeouts, 401 → renew behavior

**Done when:** unit tests for config parsers; `boss_clicker.py` uses `rf_bot.http.Client` (re-export ok temporarily).

---

## Phase C — SignalR / WebSocket

**Extract:** `_ByteReader`, `BossRoomFeed`, hub wire protocol → `rf_bot/signalr/feed.py`  
**Do not** change protocol or message parsing.

**Done when:** boss fight at 0 HP still waits on `boss.room.settled`; optional unit test with fixture bytes.

---

## Phase D — Domain `game/` (incremental)

Move in **this order**; smoke-test affected tab after each slice:

1. `game/drops_db.py` — DB, killCount, `boss_finished`, unique drops
2. `game/battles.py` — `fight`, rewards, battle helpers
3. `game/bosses.py` — queue, invites, solo, cooldown, scan cards
4. `game/medkits.py` — `MedkitStock`
5. `game/works.py` — works catalog, `perform_location`
6. `game/friends.py` — `FriendBook`, befriend, cleanup
7. `game/gear.py` — upgrade weapons/pets, `gear.json`
8. `game/casino.py`, `game/mutagens.py`
9. `game/scan.py` — `ScanQueue`, floors/statistics

Also move **`LiveSettings`** → `rf_bot/engine/live_settings.py`.

**Rule:** Anything touching `ttk`, `tk.StringVar`, dialogs → stays in `gui_desktop`; call controller instead.

**Done when:** no tkinter under `rf_bot`; manual QA items for touched features (see `04_QA_CHECKLIST.md`).

---

## Phase E — Engine loop + controller

**Extract**

- Main boss loop (~6500+) → `rf_bot/engine/loops/boss_loop.py`
- Post-fight works/upgrades → `rf_bot/engine/loops/side_effects.py`
- Orchestration → `rf_bot/engine/controller.py`

**Threading:** Keep current model (worker thread + snapshots); **do not** asyncio-migrate in this phase.

**Done when:** start/stop from GUI unchanged; `NeedsTelegramLogin` → `AuthRequired` event (see contracts doc).

---

## Phase F — Desktop GUI

1. Move all Tkinter from `boss_clicker.py` → `gui_desktop/app.py` + `gui_desktop/widgets/*`
2. Tabs 1:1: Bosses, Works, Friends, Gear, Stats, Drops, Casino, Mutagens, log strip
3. Buttons → `EngineController` only; logs → event subscription
4. `gui_desktop/prompts.py` — implements `AuthPrompt` for Telegram login
5. `boss_clicker.py` — shim:

```python
from gui_desktop.app import main
if __name__ == "__main__":
    raise SystemExit(main())
```

**Done when:** full `04_QA_CHECKLIST.md` on Windows; `boss_clicker.py` ≤50 lines or README points to `python -m gui_desktop`.

---

## Phase G — Handoff doc

Update / create `docs/03_ANDROID_IMPLEMENTATION.md` with:

- Python module → Kotlin package map
- JSON schema notes (keys only, no secrets)
- SignalR / `operationId` / UTC field conventions
- **Telethon is desktop-only;** Android uses TDLib + same `initData` exchange

**Refactor Definition of Done:** see `05_AGENT_RULES.md`.
