# Архитектура приложения

Личный sideload APK. Исходники: [android/](../android/). Пользовательская инструкция: [android/README.md](../android/README.md).

## Стек

| Слой | Реализация |
|------|------------|
| UI | Jetpack Compose Material 3, `BossScreen` + `ui/tabs/*` |
| Состояние | `BossViewModel.uiState`, `BossStore`, `StateFlow` |
| Движок | `BotEngine` → `BossRunner`; UI-мост — `EngineRuntime` (`bridge`, `player`, `battlePanel`) |
| HTTP | OkHttp, `GameApi` (белый список `/api/...`) |
| SignalR | `BattleHub` (OkHttp WebSocket) |
| Telegram | `tdlib-android` → `TelegramAuth` → `GameAuth` |
| Фон | `BotService`, foreground, `PARTIAL_WAKE_LOCK`, `START_STICKY` |
| SDK | minSdk 31, compileSdk 36, JVM 17 |

Gradle: один модуль `:app`, `applicationId` `madhouse.bot`.

## Структура пакетов

```
madhouse.bot/
  MainActivity.kt
  BossViewModel.kt
  auth/       GameAuth, TelegramAuth, TelegramPromptBus
  data/       BossStore, repository/ (config, boss DB, works/gear, setup), BotConfig, JsonConfig, JsonFiles, BossModels
  engine/           BotEngine, EngineRuntime, LogChannel
  engine/network/   GameApi (HTTP)
  engine/realtime/  BattleHub (SignalR)
  engine/loop/      BossRunner
  engine/domain/    Combat, Sides, Drops, сканы, dice/pvp/stats, …
  service/          BotService
  ui/               BossScreen, tabs/, boss/, settings/, components/
```

Контракты UI ↔ worker: [02_ENGINE_UI_CONTRACTS.md](02_ENGINE_UI_CONTRACTS.md).

## Вкладки

Сверху две секции: **Игра** и **Лечебница**.

**Игра** — `HorizontalPager` (9 страниц), подписи как в приложении:

1. Персонаж — `EngineRuntime.player`, статы, счётчики `stat_progress.json`
2. Боссы — очередь, логи, панель боя (HP и число игроков в шапке; участники с хаба/удара, без лишнего GET)
3. Работенка — `works.json`, выбор циклов
4. Прокачка — оружие / петы (`gear.json`)
5. Заначки — `stash.json`
6. Катализаторы — муты (`mutagens` в конфиге)
7. Кости — `dice` в конфиге
8. PVP — `pvp` в конфиге
9. Дроп — дропы текущей сессии (`EngineRuntime.bridge.sessionDrops`)

**Лечебница** — четыре вкладки. **Создание** (`HospitalCraftTab`): скальпель, аминазин, электрошок, зелёнка, бинт и капельница. За время пачка берётся из комнаты; за ресурсы собирается весь запас ингредиента, как только он появился. **Бригады** (`HospitalCrewsTab`): три карточки, в каждой ресурс оружия и срок вылазки. На базе бригада срезает урон, в вылазке ищет ресурс. **Боссы** (`HospitalBossesTab`): карточки с уникальным лутом (куски одежды, тату, трофей) и обычным дропом. Очередь и остановка как у боссов основной игры. На каждом боссе свои «Ходить» и «Приглашать»: по приглашениям или создавать бой самому, друзей звать или нет. Приглашение на босса из очереди важнее создания своего боя. **Дроп** (`HospitalLootTab`): журнал уникального дропа этой сессии, очищается при новом запуске.

**Настройки** (импорт JSON, Telegram, ключ) — отдельный bottom sheet, не вкладка pager.

## Цикл боя (кратко)

`BossRunner.run` читает `boss_clicker.json` и `boss_drops.json`, крутит очередь, держит `BattleHub`, вызывает `fight` / инвайты / медкиты, после боя — `Sides.kt` (работы, gear, муты, pvp по флагам), при `befriend` — `befriendAfterFight`. Создание оружия и бригады лечебницы (`HospitalCraft.kt`) идут своей корутиной и не ждут бои основной игры. Статы и кости — раз в сутки при старте. Докупка PVP-энергии — пока она за пилюли (проверка в новые сутки и при старте); после цены в баксах бои только на своей энергии. PVP-бои — после каждого боя с боссом, если `energy.current > 0`. Бои лечебницы (`HospitalFight.kt`) идут отдельной корутиной и не ждут эту очередь: вход, если суммарный урон Скальпеля, Аминазина и Электрошока закрывает 3% или 10% здоровья конкретного босса. В бою сначала тратится более слабое, превышение нормы допустимо. Сначала берётся подходящее приглашение на босса из очереди. Подходящих нет — если у босса «создавать самому», бой открывается сам, и только тогда при «все друзья» в него уходит список друзей. В чужой бой друзей не зовём. В своём бою друзей зовём раз в 31 секунду, пока у босса больше половины здоровья; после 429 повтор через 2 секунды. Если бой закрылся раньше и удар или лечение получили 409 `clan_boss_fight_over`, цикл читает `GET /api/clan-hub/fights/{id}` и `GET /api/clan-hub/fights/{id}/result` и пишет награды. В бою удар раз в 2 секунды. До 3% здоровья босса пачка берётся на ходу из x1, x5, x10, x50, x100: самая большая, которая не больше остатка до этих 3% и не больше остатка оружия. При цели 10% всё, что выше 3%, бьётся по одной штуке. Каждая попытка пишется в журнал лечебницы. Оставшееся здоровье текущего босса видно на вкладке боссов. После 429 пауза 6 секунд. Как только свой урон с критами закрыл 3% или 10% максимального здоровья босса из ответа боя, удары прекращаются, бой досматривается. Если оружие кончилось раньше, цикл ждёт следующий сбор. Когда уникальный лут собран, босс снимается с очереди. При 0% и ниже 35% HP лечится капельницей, если её нет — бинтом, иначе зелёнкой. Пока здоровье на нуле, удары не отправляются.

## JSON

Полный перечень ключей: [01_CONFIG_AND_DATA.md](01_CONFIG_AND_DATA.md).

## Сборка и QA

```text
cd android
.\gradlew.bat assembleDebug
```

Чеклист на устройстве: [04_QA_CHECKLIST.md](04_QA_CHECKLIST.md).