# Agent execution rules

## Authority

- **Behavior spec:** `boss_clicker.py` docstring lines 1–148
- **Stage docs:** `docs/00` … `05` — follow order; do not skip contracts (`02`) before Phase E

## Strict rules

1. **No feature changes** — move/refactor only unless user asks otherwise
2. **No tkinter in `rf_bot`** — verify every phase
3. **No Android code** during Phase 1 except `03` map updates
4. **No commits** unless user requests (per user git rules)
5. Do not log secrets (token, initData, session paths)

## Workflow

1. Read `00_OVERVIEW.md`
2. Implement `02_ENGINE_UI_CONTRACTS.md` stubs
3. Run `01_REFACTORING_PLAN.md` phases **A → G** in order
4. Do not start Phase F (GUI move) until `Client` + `BossRoomFeed` + one vertical boss fight slice work via `rf_bot`
5. After each Phase D slice → relevant items in `04_QA_CHECKLIST.md`

## Risks

| Risk | Mitigation |
|------|------------|
| Big-bang commit | One phase per logical commit when user wants commits |
| Hidden tkinter deps | `rg tkinter rf_bot` after every phase |
| Global state | Eliminate module-level `LIVE` and log globals; use controller |
| Circular imports | `game/*` must not import `engine/controller`; controller imports game |
| Behavior drift | Compare logs with pre-refactor binary on same config |

## Phase 1 Definition of Done

- [x] `rf_bot` package isolated; **zero** tkinter imports
- [x] `gui_desktop` is the only UI layer
- [x] `EngineController` + events are the sole UI↔engine boundary
- [ ] `04_QA_CHECKLIST.md` desktop section complete
- [x] `03_ANDROID_IMPLEMENTATION.md` module map filled / accurate
- [x] README: run via `python -m gui_desktop` (or documented shim)
- [x] `boss_clicker.py` thin entry or deprecated with pointer

## Phase 2 start condition

User explicitly requests Android work **and** Phase 1 DoD is met.  
Then follow `03_ANDROID_IMPLEMENTATION.md` only.

## Suggested commit messages (when user asks)

- `refactor: add rf_bot package skeleton`
- `refactor(rf_bot): extract http client and config loaders`
- `refactor(rf_bot): extract signalr boss room feed`
- `refactor(rf_bot): extract game/<module>`
- `refactor(rf_bot): add engine controller and boss loop`
- `refactor(gui): move tkinter to gui_desktop`
