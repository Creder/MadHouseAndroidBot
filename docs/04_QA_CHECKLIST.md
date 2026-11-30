# QA checklist

Use after **each** refactor slice (Phase D+) and before Phase 1 Done.  
Re-run on Android after Phase 2 MVP and full parity.

## Automated (`tests/`)

- [x] Config parsers: `parse_stop`, medkits, invite modes, work ids
- [x] `boss_finished`, unique drops, workId formula `(floorNumber-1)*3+segment`
- [x] `write_json_atomic` — deny write → skip, no crash
- [x] `token_expiry` / `token_is_fresh` (auth module)
- [x] SignalR frame parse (fixture bytes) if available

## Manual — auth & token

- [ ] First Telegram login (api_id, api_hash, phone, code, 2FA if any)
- [ ] Token renew on 401 without pasting token
- [ ] Paste token in config still works (if supported today)

## Manual — bosses

- [ ] Queue circle, solo + invites, `invite_wait_seconds`
- [ ] `accept_from` usernames, `accept_from_invite`
- [ ] Medkits: use/prevent_death/buy, heal_10 / heal_full
- [ ] Fight at 0 HP without medkits — WebSocket settle → reward
- [ ] Stop modes: unique_drops, reward_level, never, either
- [ ] Live setting changes while loop running

## Manual — works & gear

- [ ] Checked works run top-to-bottom after each boss fight
- [ ] Gear upgrade between fights; restore previous weapon/pet

## Manual — friends & stats

- [ ] Befriend battle participants (config on/off)
- [ ] Friends tab reload; clan leaderboard refresh on start
- [ ] Cleanup by clan / min level (button jobs only)
- [ ] Stats refresh from server; killCount increment on kill
- [ ] Boss scan updates `data/boss_drops.json`

## Manual — side features

- [ ] Casino loop (if enabled in config)
- [ ] Mutagens (if enabled)
- [ ] Drop log; mutagen-only fight omitted from Drop tab (per spec)

## Manual — resilience

- [ ] HTTP 500 / timeout → fatal log + pause + continue
- [ ] Stop and restart without killing process
- [ ] `data/boss_drops.json` locked file → skip save, retry later

## Desktop-only gate (Phase 1 Done)

- [x] `rg tkinter rf_bot` empty
- [ ] `python -m gui_desktop` (or shim `boss_clicker.py`) full checklist above
