# Android-приложение (фактическая реализация)

Личный sideload APK; без бэкенда и удалённого ПК. Исходники — каталог [android/](../android/).

---

## Стек

| Слой | В проекте |
|------|-----------|
| UI | Jetpack Compose Material 3 |
| Архитектура UI | `BossViewModel` + `StateFlow` из `EngineBridge` / store |
| HTTP | OkHttp (`GameApi.kt`) |
| SignalR | `BattleHub.kt` (разделитель `0x1e`, handshake JSON) |
| Telegram | `io.github.tdlib-android` → `initData` → `GameAuth` |
| Фон | `BotService`, `START_STICKY`, уведомление «бот работает» |
| minSdk / compileSdk | 31 / 36 (`app/build.gradle.kts`) |

Python и Chaquopy **не** используются. Каталог `android/pip-deps/` — устаревший след эксперимента.

---

## Gradle

Один модуль:

```
MadHouseAndroidBot/
  android/
    settings.gradle.kts   # include(":app")
    app/                  # applicationId madhouse.bot
```

Ранее в плане фигурировали `:core` и `:telegram`; логика сведена в `madhouse.bot.*` внутри `:app`.

---

## Соответствие слоёв (Python-план → Kotlin)

| Было в плане (`rf_bot/…`) | Сейчас в репо |
|---------------------------|---------------|
| `engine/controller` | `BotEngine` + поток в `BossRunner` |
| `engine/events` | `EngineBridge` (`postLog`, `postBattle`, `postRunning`, дропы сессии) |
| `http/client` | `game/GameApi.kt` |
| `signalr/feed` | `game/BattleHub.kt` |
| `loops/boss_loop` | `game/BossRunner.kt` |
| `loops/side_effects` | `game/Sides.kt`, вызовы из `BossRunner` |
| `game/*` (бои, дропы, друзья, казино…) | `engine/game/*.kt` |
| `config` + persistence | `data/BossStore.kt`, `data/BossModels.kt` |
| `auth/telegram` | `auth/TelegramAuth.kt`, `auth/GameAuth.kt` |
| Desktop `AuthPrompt` | `TelegramPromptBus` + диалог в UI |
| `gui_desktop` | `ui/BossScreen.kt`, `ui/SideScreens.kt` |

HTTP и SignalR для боя выполняются на worker-потоке; UI читает снимки и `StateFlow`.

---

## Вкладки UI (`BossScreen`)

Порядок страниц в `HorizontalPager`: персонаж, боссы, работы, снаряжение, тайник, муты, кости, PvP, дроп за сессию (индексы 0–8). Настройки и импорт JSON — отдельный поток в том же экране.

---

## Telegram и токен игры

1. `telegram.json` — `api_id`, `api_hash`, `phone`, опционально `bot`.
2. TDLib → mini-app → `initData` с `hash=`.
3. `POST /api/auth/telegram` с телом `{ "initData": "…" }` — как на десктопе.
4. JWT в `token.txt`; обновление при 401 через `BotEngine.renewToken`.

Не логировать JWT, `initData`, `api_hash`, байты сессии. `telegram.session` (Telethon) на устройство **не** импортируется.

Альтернативы: импорт готового `token.txt` или одноразовый `init_data.txt`.

---

## JSON (имена и смысл)

Как на десктопе; на телефоне всё в корне `filesDir`.

- `boss_clicker.json` — очередь боссов, инвайты, работы, медкиты, казино, муты, друзья/кланы и глобальные флаги (см. парсеры в `BossStore` / `BossModels`).
- `boss_drops.json` — `updatedAt`, `bosses[]` с полями id, этаж, killCount, remaining, unlocked и т.д.
- `works.json`, `gear.json` — каталоги и циклы/уровни.
- `stat_progress.json` — used/limit/remaining по madness/aggression/rage (в т.ч. с `/api/me`).

Атомарная запись: temp-файл + replace (паттерн в `BossStore`).

## `operationId`

Префиксы как в десктоп-спеке: `boss-start`, `work-…`, `combat-attack`, `combat-item-use`, `dice-collect` / `dice-start` / `dice-reroll`, и т.д.

---

## Foreground service

- Канал уведомлений обязателен для длительного цикла.
- Действие «Стоп» в уведомлении → `BotEngine.stop`.
- После `onTaskRemoved` сервис может перезапуститься, если бот был включён.
- Пользователю нужно исключение из оптимизации батареи (см. README).

---

## Сборка

```text
cd android
.\gradlew.bat assembleDebug
```

APK: `app/build/outputs/apk/debug/app-debug.apk`.

Проверка паритета — [04_QA_CHECKLIST.md](04_QA_CHECKLIST.md) на физическом устройстве.