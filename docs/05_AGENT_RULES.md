# Правила для агентов

## Контекст

- Только Android: `android/app`, пакет `madhouse.bot`.
- Эталон поведения — логика в коде и чеклист [04_QA_CHECKLIST.md](04_QA_CHECKLIST.md), не внешние доки.

## Строгие правила

1. Без смены игровой логики, если пользователь не просит — фиксы и мелкие UX-правки.
2. Не логировать JWT, `initData`, `api_hash`, байты сессии.
3. Коммиты — только по запросу пользователя.
4. Минимальный diff, стиль как в соседних Kotlin-файлах.

## Карта файлов

| Область | Файлы |
|---------|--------|
| UI / вкладки | `ui/BossScreen.kt`, `ui/tabs/*`, `ui/boss/*` |
| Состояние | `BossViewModel.kt` |
| JSON / импорт | `data/BossStore.kt`, `data/BossModels.kt` |
| Цикл боссов | `engine/loop/BossRunner.kt`, `BotEngine.kt` |
| HTTP / WS | `engine/network/GameApi.kt`, `engine/realtime/BattleHub.kt` |
| Стороны | `engine/domain/Sides.kt`, `Friends.kt`, `DiceGame.kt`, … |
| Фон | `service/BotService.kt` |
| Telegram | `auth/TelegramAuth.kt`, `auth/GameAuth.kt` |

Worker-поток: сеть и SignalR; UI — `EngineRuntime.bridge` / `StateFlow` ([02_ENGINE_UI_CONTRACTS.md](02_ENGINE_UI_CONTRACTS.md)).

## Документация

После изменения формата JSON, вкладок или API игры — обновить `01_CONFIG_AND_DATA.md`, `03_ANDROID_IMPLEMENTATION.md` и при необходимости `android/README.md`.

## Коммиты (по запросу)

- `feat(android): …`
- `fix(android): …`
- `docs: …`