# Project overview (MadHouse bot → mobile)

## Current state

- **Repo:** `MadHouseAndroidBot`
- **Entry:** `boss_clicker.py` (~7300 LOC) — Tkinter GUI + HTTP + SignalR + game loops + JSON persistence mixed together
- **Auth:** `telegram_auth.py` — Telethon → mini app `initData` → `POST /api/auth/telegram` → JWT (`token.txt`)
- **Game API:** `https://cargohustle.online` (REST + `wss://.../api/hubs/game` SignalR)
- **Behavior spec:** module docstring at top of `boss_clicker.py` (lines 1–148)

## Product goals

| Goal | Detail |
|------|--------|
| Distribution | Personal use only; **not** Google Play |
| Runtime | **Fully on-device** (phone); no PC remote control |
| Phase 1 | Python refactor: **backend package + thin desktop GUI** (parity with today) |
| Phase 2 | Native **Android** (Kotlin); port `rf_bot` logic, new UI |

## Invariants (do not break)

- Same JSON files and semantics: `boss_clicker.json`, `data/boss_drops.json`, `data/works.json`, `data/friends.json`, `data/gear.json`, `token.txt`, `telegram.json`, `telegram.session`
- Same API behavior, 401 → token renew, `BotStopped`, `NeedsTelegramLogin`, fatal log, atomic JSON writes
- No gameplay “improvements” during refactor — move code only

## Target layout

```
MadHouseAndroidBot/
  rf_bot/              # backend, NO tkinter
  gui_desktop/         # Tkinter only
  tests/
  docs/                # stage plans (this folder)
  boss_clicker.py      # thin shim → gui_desktop (after refactor)
  telegram_auth.py     # move to rf_bot/auth later; keep shim
```

## Doc map (read order)

1. `01_REFACTORING_PLAN.md` — Python phases A–G
2. `02_ENGINE_UI_CONTRACTS.md` — APIs before moving code
3. `03_ANDROID_IMPLEMENTATION.md` — Kotlin port (after refactor Done)
4. `04_QA_CHECKLIST.md` — regression
5. `05_AGENT_RULES.md` — execution rules + Definition of Done
