# Правила для агентов (текущий репозиторий)

## Контекст

- Репозиторий **только Android** (`android/app`, пакет `madhouse.bot`).
- Поведение бота должно совпадать с десктопным эталоном там, где функция уже портирована.
- Документы `01_REFACTORING_PLAN.md` и `02_ENGINE_UI_CONTRACTS.md` — архив Python-плана.

## Строгие правила

1. **Без «улучшений» геймплея** — если пользователь не просит иное: багфиксы и паритет, не новая логика.
2. **Секреты** — не логировать JWT, `initData`, `api_hash`, содержимое сессий.
3. **Коммиты** — только по запросу пользователя.
4. **Минимальный diff** — в стиле существующего Kotlin/Compose кода.

## Где что менять

| Область | Файлы |
|---------|--------|
| UI / вкладки | `ui/BossScreen.kt`, `ui/SideScreens.kt` |
| Состояние экрана | `BossViewModel.kt` |
| JSON, импорт | `data/BossStore.kt`, `data/*Models.kt` |
| Цикл боссов | `engine/game/BossRunner.kt`, `BotEngine.kt` |
| HTTP / хаб | `engine/game/GameApi.kt`, `BattleHub.kt` |
| Фон | `service/BotService.kt` |
| Telegram | `auth/TelegramAuth.kt`, `auth/GameAuth.kt` |

Worker-поток: тяжёлая сеть и SignalR не на main thread; в UI — через `EngineBridge` / `StateFlow`.

## Проверка

После нетривиальных изменений — пункты из `04_QA_CHECKLIST.md` на устройстве (босс, 401→renew, медкиты, стоп/старт сервиса).

## Сообщения коммитов (если просят закоммитить)

- `feat(android): …` — новая вкладка или игровая функция
- `fix(android): …` — исправление
- `docs: …` — только документация