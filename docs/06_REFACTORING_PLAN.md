# План рефакторинга (Android)

Цель: упростить сопровождение **без** смены игрового поведения. Не целимся в multi-module Clean Architecture — личный sideload APK.

Критерий готовности каждой фазы: [04_QA_CHECKLIST.md](04_QA_CHECKLIST.md) на устройстве.

## Диагностика (актуально)

| Симптом | Статус |
|---------|--------|
| Крупные файлы UI/store | **Снято** — вкладки в `ui/tabs/*`, `BossStore` ~320 строк |
| Парсинг `boss_clicker.json` | **Снято** — `BotConfig` / `JsonConfig` для UI и `BossRunner` |
| Бой в UI | **Снято** — `BattleSnapshot` через `EngineRuntime` → `EngineBridge` |
| State во ViewModel | **Снято** — `BossUiState` + `uiState` в Compose |
| Глобальные `object` движка | **Снято** — состояние в `EngineRuntime`; `EngineBridge` / `PlayerBoard` / `BattleBoard` — фасады |
| Запись JSON | **Снято** — `JsonFiles` / репозитории |

Опционально позже: JVM-модуль `:engine` (фаза 4), дальнейшее дробление `BossScreen`.

## Фаза 0 — Правила

- Один логический срез = один коммит (если коммитим).
- Без новых фич в ветке рефакторинга.
- Движок: сеть и SignalR только на worker-потоке ([02_ENGINE_UI_CONTRACTS.md](02_ENGINE_UI_CONTRACTS.md)).

## Фаза 1 — **сделано**

1.1 Единый конфиг · 1.2 Battle snapshot · 1.3 Atomic JSON

## Фаза 2 — **сделано**

2.1 Репозитории и тонкий `BossStore` · 2.2 UI по файлам · 2.3 `BossUiState` / `BossCatalogScanner` · `SetupRepository` (auth/import) · `BossScreen` на `uiState`

## Фаза 3 — **сделано**

- `EngineRuntime` (`bridge`, `player`, `battlePanel`) + lifecycle `onEngineStarting` / `onEngineStopped`
- Подпакеты `engine/network`, `realtime`, `loop`, `domain`
- `LogChannel`

## Фаза 4 — Опционально

- Gradle `:engine` (JVM) + unit-тесты парсеров

## Не трогать без нужды

- `BattleHub` (протокол SignalR)
- `TelegramAuth` / TDLib

## Порядок дальше

1. QA по [04_QA_CHECKLIST.md](04_QA_CHECKLIST.md)
2. Push `develop`
3. Фаза 4 — только если захочешь автотесты парсеров