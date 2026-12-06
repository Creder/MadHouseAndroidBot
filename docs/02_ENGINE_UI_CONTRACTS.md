# Граница UI ↔ движок

Реализация для Android: worker-поток (`madhouse-kotlin`) + главный поток (Compose).

## Управление жизненным циклом — `BotEngine`

| Метод | Назначение |
|-------|------------|
| `start(context)` | Останавливает предыдущий поток, создаёт `BossRunner`, проверяет JWT, запускает `run(token)` |
| `stop(context)` | `runner.stop = true`, `join` до 8 с |
| `freshToken` / `renewToken` | Чтение `token.txt` или обновление через `TelegramAuth` + `GameAuth` |

Старт/стоп с UI обычно через `BotService` (foreground), не напрямую из Activity.

## События на UI — `EngineRuntime.bridge`

Вызывается из worker-потока; обновления `StateFlow` маршалятся на main через `Handler`.

| API | Потребитель |
|-----|-------------|
| `postLog(channel, line)` | Каналы: `Main`, `Battle`, `Work`, `Gear`, `Friend`, `Drop`, `Casino`, `Mutagen`, … — логи на вкладке боссов |
| `postBattle(BattleSnapshot)` | Панель боя внизу на вкладке «Боссы» (`EngineRuntime.battlePanel` → main thread) |
| `postRunning(running)` | Синхронизация кнопки Старт/Стоп |
| `postActivity(text)` | Подзаголовок под MadHouse: бой / PVP / казино / прокачка / работенка / ожидание |
| `postDropsChanged()` | Сразу перечитать карточку босса после дропа (без ожидания вкладки «Заначки») |
| `postUniqueDropAlert` | Системное уведомление, когда с босса выпал уникальный предмет |
| `postSessionDrop` / `clearSessionDrops` | Вкладка «Дроп» за сессию |

Подписка в UI: `BossViewModel` и Compose `collectAsStateWithLifecycle()`.

## Состояние экрана — `BossViewModel`

| Источник | Данные |
|----------|--------|
| `BossStore` | Боссы, глобальные настройки, работы, gear, side settings |
| `EngineRuntime.bridge` | Логи, бой, `engineRunning`, дропы сессии |
| `EngineRuntime.player` | Карточка персонажа (`readPlayer` / `/api/me`) |
| `TelegramPromptBus` | Модальный ввод кода 2FA / пароля TDLib |

Тяжёлые операции (сканы, `fetchStatProgressFromServer`) — `viewModelScope` + `Dispatchers.IO`, UI обновляется на Main.

## Авторизация

| Компонент | Роль |
|-----------|------|
| `GameAuth` | Обмен `initData` → JWT, запись `token.txt` |
| `TelegramAuth` | TDLib, mini-app, вызов `TelegramPromptBus.ask` |
| `GameApi` | HTTP с белым списком путей, 401 → `renew()` |

Промпт Telegram реализован в `BossScreen` (диалог по `TelegramPromptBus.active`).

## Правила потоков

- `GameApi.request`, `BattleHub`, цикл в `BossRunner` — **только** worker-поток.
- Прямых сетевых вызовов из `@Composable` нет.
- Остановка кооперативная: `stopped()` замыкание и `Runner.stop`.

## HTTP и хаб

- База: `https://cargohustle.online` (`GameApi.GAME_BASE`).
- WebSocket: `wss://cargohustle.online/api/hubs/game?access_token=…`.
- Кадры SignalR: разделитель `U+001E`, handshake `{"protocol":"json","version":1}`.

## `operationId`

Формат `prefix-uuid` или uuid (`GameApi.op`). Примеры префиксов: `boss-start`, `combat-attack`, `combat-item-use`, `work-<id>-task-<id>`, `dice-start`, `dice-reroll`, `dice-collect`, `combat-start`, `combat-refill`.

Время с полями `*Utc` — `parseUtc` в `Drops.kt` (UTC, дробные секунды до 6 знаков).