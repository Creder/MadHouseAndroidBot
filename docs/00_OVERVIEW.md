# MadHouseAndroidBot — обзор

## Текущее состояние репозитория

| | |
|---|---|
| **Продукт** | Android-бот для MadHouse (Telegram mini-app), только личное использование, без Google Play |
| **Код** | Один модуль Gradle `:app`, пакет `madhouse.bot` |
| **UI** | Jetpack Compose — `BossScreen` (вкладки), `SideScreens.kt` |
| **Движок** | `BotEngine` → рабочий поток `BossRunner` (OkHttp + SignalR в `BattleHub`) |
| **Фон** | `BotService` (foreground + `PARTIAL_WAKE_LOCK`) |
| **Telegram** | TDLib (`TelegramAuth`), не Telethon / Chaquopy |
| **Игра** | REST `https://cargohustle.online`, hub `wss://…/api/hubs/game` |

Сборка и вход — [android/README.md](../android/README.md).

## Раскладка исходников

```
android/app/src/main/java/madhouse/bot/
  MainActivity.kt          # Compose entry
  BossViewModel.kt         # UI state, импорт JSON, сканы
  auth/                    # GameAuth, TelegramAuth, TelegramPromptBus
  data/                    # BossStore, модели, запись JSON
  engine/
    BotEngine.kt           # старт/стоп потока
    EngineBridge.kt        # логи, бой, StateFlow → UI
    game/                  # HTTP, бой, боссы, стороны, казино, PvP, …
  service/BotService.kt
  ui/BossScreen.kt, SideScreens.kt
```

## Файлы данных (внутри приложения)

Все лежат в `context.filesDir` (см. `BossStore.kt`), без подпапки `data/` как на ПК:

| Файл | Назначение |
|------|------------|
| `boss_clicker.json` | Настройки бота (импорт с десктопа) |
| `boss_drops.json` | База боссов, kill count, дропы |
| `works.json`, `gear.json` | Работы и экипировка |
| `stash.json` | Снимок тайника |
| `stat_progress.json` | Счётчики прокачки статов |
| `token.txt`, `telegram.json`, `init_data.txt` | Секреты / вход |
| `tdlib/` | Сессия TDLib (не `telegram.session` с ПК) |

Семантика ключей в `boss_clicker.json` и сопутствующих JSON — как у десктопного бота; формат совместим для импорта конфигов.

## Карта документации

| Документ | Когда читать |
|----------|----------------|
| [android/README.md](../android/README.md) | Сборка APK, батарея, JWT / Telegram |
| [03_ANDROID_IMPLEMENTATION.md](03_ANDROID_IMPLEMENTATION.md) | Архитектура **как реализовано** |
| [04_QA_CHECKLIST.md](04_QA_CHECKLIST.md) | Ручная проверка на устройстве |
| [01_REFACTORING_PLAN.md](01_REFACTORING_PLAN.md), [02_ENGINE_UI_CONTRACTS.md](02_ENGINE_UI_CONTRACTS.md), [05_AGENT_RULES.md](05_AGENT_RULES.md) | **Архив:** план Python-рефакторинга; в этом репо нет `rf_bot` / `boss_clicker.py` |