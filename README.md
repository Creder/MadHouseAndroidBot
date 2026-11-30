# MadHouseAndroidBot

Бот для игры **MadHouse** в Telegram: очередь боссов, бой по SignalR, работы, снаряжение и остальные циклы — всё на телефоне.

Личный sideload APK, без Google Play.

## Быстрый старт

1. Собери APK — [android/README.md](android/README.md).
2. Установи на устройство (Android 12+, API 31).
3. В приложении: **Настройки** → Telegram или ключ игры → импорт `boss_clicker.json` и при необходимости `boss_drops.json` → **Старт**.

## Документация

| Файл | Содержание |
|------|------------|
| [android/README.md](android/README.md) | Сборка, вход, батарея, файлы данных |
| [docs/00_OVERVIEW.md](docs/00_OVERVIEW.md) | Обзор репозитория |
| [docs/01_CONFIG_AND_DATA.md](docs/01_CONFIG_AND_DATA.md) | JSON и файлы на устройстве |
| [docs/02_ENGINE_UI_CONTRACTS.md](docs/02_ENGINE_UI_CONTRACTS.md) | UI ↔ движок |
| [docs/03_ANDROID_IMPLEMENTATION.md](docs/03_ANDROID_IMPLEMENTATION.md) | Архитектура и вкладки |
| [docs/04_QA_CHECKLIST.md](docs/04_QA_CHECKLIST.md) | Проверки перед использованием |
| [docs/06_REFACTORING_PLAN.md](docs/06_REFACTORING_PLAN.md) | План рефакторинга (для разработки) |