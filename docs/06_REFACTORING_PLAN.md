# План рефакторинга (Android)

Цель: упростить сопровождение **без** смены игрового поведения. Не целимся в multi-module Clean Architecture — личный sideload APK.

Критерий готовности каждой фазы: [04_QA_CHECKLIST.md](04_QA_CHECKLIST.md) на устройстве.

## Диагностика (текущее состояние)

| Симптом | Где | Зачем чинить |
|---------|-----|--------------|
| ~~Крупные файлы~~ | ~~`SideScreens`~~ **2.2**, `BossStore` **~400** после **2.1** | Регрессии при правках |
| Двойной парсинг конфига | `BossStore` vs `BossRunner.readSettings()` | Риск рассинхрона UI и движка |
| ~~Бой: текст → парсинг~~ | ~~`parseBattlePanel`~~ | **1.2:** `BattleSnapshot` в `EngineBridge` |
| Дублирование state | `BossStore` + много `MutableStateFlow` в `BossViewModel` | Boilerplate |
| Синглтоны | `BotEngine`, `EngineBridge`, `PlayerBoard`, `BattleBoard` | Сложно тестировать |
| Разная запись JSON | `BossStore.writeText` vs `.tmp` в `Drops`/`Sides` | Разное поведение при сбое |

Структура пакетов `auth` / `data` / `engine` / `ui` **уже разумная**; задача — убрать дубли и нарезать «богов».

## Фаза 0 — Правила

- Один логический срез = один коммит (если коммитим).
- Без новых фич в ветке рефакторинга.
- Движок: сеть и SignalR только на worker-потоке ([02_ENGINE_UI_CONTRACTS.md](02_ENGINE_UI_CONTRACTS.md)).

## Фаза 1 — Высокий ROI (сначала)

### 1.1 Единый конфиг — **сделано**

- `data/BotConfig.kt`, `data/JsonConfig.kt` — общий разбор `boss_clicker.json` (`Settings`, `GlobalSettings`, dice/stats/pvp).
- `BossRunner.loadSettings()` → `BotConfig.loadOrEmpty(filesDir).engineSettings()`.
- `BossStore` → `JsonConfig.parseGlobalSettings` / `parseDiceSettings` / … при `reload()`.
- Запись JSON в store по-прежнему read-modify-write; **1.3** — общий atomic write.

### 1.2 Бой без round-trip строки — **сделано**

- `EngineBridge.battle: StateFlow<BattleSnapshot>`; `BattleBoard` собирает снимок из JSON участников.
- `BossViewModel` подписан напрямую; `BattleText.kt` / `parseBattlePanel` удалены.

### 1.3 Atomic JSON — **сделано**

- `data/JsonFiles.kt`: `writeAtomic`, `writeJson`, `unescapeJsonUnicode`.
- `boss_clicker.json`, `boss_drops.json` (`DropDb.save`), `works.json`/`gear.json`/`stash.json`, `stat_progress`, `pvp_energy_refills`, сканы каталога — через общий helper.

## Фаза 2 — Нарезка файлов

- **BossStore** → `ConfigRepository`, `BossDatabaseRepository`, `WorksGearRepository`, тонкий `BossStore`.
- **2.1 сделано:** `BossDatabaseRepository` (merge, refreshProgress, stash links), `WorksGearRepository` (works/stash/gear load+refresh), `ConfigRepository.parseMutagens` / `parseSideActivities`; `BossStore` — оркестрация + auth/import/stat_progress.
- **UI** → `ui/tabs/*`, `ui/SettingsSheet.kt`, короткий `BossScreen`.
- **2.2 сделано:** все вкладки в `ui/tabs/*`, боссы в `ui/boss/*`, `BossScreen` только координатор; `SideScreens.kt` удалён.
- **2.3 сделано:** `BossUiState` + единый `_uiState` во ViewModel; сканы в `BossCatalogScanner`.
- **BossViewModel** → при желании UI может перейти на `uiState` напрямую (сейчас — производные `StateFlow`).

## Фаза 3 — По необходимости

- `EngineRuntime` вместо глобальных `object` (опционально, если понадобится).
- ~~Подпакеты `engine/network`, `realtime`, `loop`, `domain`.~~ **сделано** — вместо плоского `engine/game/`.
- ~~Enum `LogChannel` в `EngineBridge`.~~ **сделано** — типизированные каналы журнала.

## Фаза 4 — Опционально

- Gradle `:engine` (JVM) + unit-тесты парсеров.
- Не обязателен для личного APK.

## Порядок работ

1. Фаза 1.1 (единый конфиг)
2. Фаза 1.2 (battle snapshot)
3. Фаза 2.2 (UI по файлам)
4. ~~Фаза 2.1 (репозитории)~~
5. Фаза 2 (BossViewModel state) или фаза 3 при росте проекта

## Не трогать в начале

- `BattleHub` (протокол SignalR)
- `TelegramAuth` / TDLib
- Дробление на много ViewModel без нужды

## Оценка

| Фаза | Объём |
|------|--------|
| 1 | 2–4 вечера |
| 2 | 3–5 вечеров |
| 3 | по запросу |