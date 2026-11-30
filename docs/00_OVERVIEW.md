# MadHouseAndroidBot — обзор

## Репозиторий

| | |
|---|---|
| **Продукт** | Android-бот для MadHouse (Telegram mini-app), личный sideload |
| **Модуль** | Gradle `:app`, `madhouse.bot` |
| **UI** | Jetpack Compose — `BossScreen`, `SideScreens.kt` |
| **Движок** | `BotEngine` → `BossRunner` (OkHttp + `BattleHub`) |
| **Фон** | `BotService` + `PARTIAL_WAKE_LOCK` |
| **Telegram** | TDLib (`TelegramAuth`) |
| **Игра** | `https://cargohustle.online`, hub `wss://cargohustle.online/api/hubs/game` |

Сборка и первый запуск: [android/README.md](../android/README.md).

## Исходники

```
android/app/src/main/java/madhouse/bot/
  MainActivity.kt, BossViewModel.kt
  auth/, data/, engine/ (network, realtime, loop, domain), service/, ui/
```

## Данные на устройстве

См. таблицу в [01_CONFIG_AND_DATA.md](01_CONFIG_AND_DATA.md). Кратко: `boss_clicker.json`, `boss_drops.json`, `works.json`, `gear.json`, `stash.json`, `stat_progress.json`, секреты (`token.txt`, `telegram.json`, `tdlib/`).

## Документация

| Файл | Назначение |
|------|------------|
| [android/README.md](../android/README.md) | Сборка, JWT, батарея |
| [01_CONFIG_AND_DATA.md](01_CONFIG_AND_DATA.md) | Ключи JSON и файлы |
| [02_ENGINE_UI_CONTRACTS.md](02_ENGINE_UI_CONTRACTS.md) | UI ↔ worker |
| [03_ANDROID_IMPLEMENTATION.md](03_ANDROID_IMPLEMENTATION.md) | Архитектура и вкладки |
| [04_QA_CHECKLIST.md](04_QA_CHECKLIST.md) | Ручная проверка |
| [05_AGENT_RULES.md](05_AGENT_RULES.md) | Правила правок в коде |
| [06_REFACTORING_PLAN.md](06_REFACTORING_PLAN.md) | План рефакторинга кода |