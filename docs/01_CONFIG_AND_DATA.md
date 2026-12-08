# Конфигурация и файлы данных

Все пути — `context.filesDir` приложения (`madhouse.bot`). Импорт через **Настройки** в UI.

## `boss_clicker.json`

Главный конфиг. Часть полей правится только импортом/ручным JSON, часть — через экран **Боссы** и глобальные диалоги в приложении.

### Очередь боссов

Массив `bosses[]` (только включённые в UI при сохранении):

| Поле | Значения |
|------|----------|
| `name` | Имя босса (как в `boss_drops.json`) |
| `stop` | Условие остановки (unique, level, never, either, …) |
| `approach` | `invites` \| `solo` |
| `invite` | `all` \| `clan` \| `none` |

### Приглашения и задержки

| Ключ | Смысл |
|------|--------|
| `invite_poll_seconds` | Интервал опроса инвайтов (движок, по умолчанию 3) |
| `invite_wait_seconds` | Ожидание участников (UI / глобальные настройки) |
| `accept_from` | Список ников через запятую |
| `accept_from_invite` | `yes` / `no` — принимать инвайты от всех |
| `extra_delay_ms` | Массив `[min, max]` паузы между действиями |
| `befriend` | `yes` / `no` — заявки в друзья после боя (`Friends.kt`) |

### Медкиты

Объект `medkits`:

| Ключ | По умолчанию |
|------|----------------|
| `use`, `buy`, `prevent_death` | `yes` |
| `buy_quantity` | 100 |
| `type` | `heal_10` или `heal_full` |
| `buy_currency` | `gold` (по умолчанию) или `pills` — валюта докупки аптечек |

### Сторонние циклы (в `BossRunner` / `Sides.kt`)

| Ключ | Назначение |
|------|------------|
| `work_ids` | Массив id работ после боя |
| `upgrade_weapons`, `upgrade_pets` | Id для прокачки между боями |
| `upgrade_weapon_currency`, `upgrade_pet_currency` | Валюта апгрейда |
| `mutagens` | `enabled`, `targets` — ключи `I A X F S Z W` → count |
| `dice` | `enabled`, `free`, `paid`, `paid_count` (лимит платных за «пачку»; −1 в JSON после каждой успешной платной игры), `priority_combos`; раз в сутки (старт / после 00:00) |
| `character_stats` | `madness`, `aggression`, `rage` — `yes`/`no`; движок качает раз в сутки (старт бота / после 00:00), не между боями |
| `pvp` | `enabled`, `buy_energy_pills` (пока refill за пилюли; баксы закрывают докупку до следующих суток или перезапуска), `buy_medkits`, `max_refreshes`; бои после босса |
| `hospital` | Лечебница. Предметы `scalpel`, `syringe`, `shock`, `zelenka`, `bandage`, `drip`: `enabled` — пачка за время (`amount`, `0` — максимальная из комнаты), `resources` — сразу собрать всё, что есть (`POST /api/clan-hub/products/assemble`, число = `ingredientHave`). `crews` — бригады `0..2`: `enabled`, `productId` (только оружие), `durationMs` (`0` — самый долгий открытый срок). Сроки вылазки: 30/60 мин с 1 ур. ворот, 2 ч с 2, 4 ч с 4, 8 ч с 7, 12 ч с 10. Бригады открываются на 1, 3 и 6 ур. ворот. Между боями: сбор времени, сборка за ресурсы и вылазка (`/gate/sorties/start`, `/gate/sorties/collect`) |

## `boss_drops.json`

База боссов: `updatedAt`, `bosses[]` с `id`, `name`, этаж, `killCount`, `remaining`, `unlocked`, награды и т.д. Обновляется сканом в UI и после убийств; запись на диск — `JsonFiles.writeJson` (`.tmp` + rename, как раньше в `Drops.kt`).

## `works.json` / `gear.json`

Каталоги с сервера. Id работы на этаже: `(floorNumber - 1) * 3 + segment` (например этаж 5, сегмент 1 → 13). В UI у работ — поле `cycles` (сколько раз выполнить за проход).

## `stash.json`

Снимок тайника для вкладки «Заначки».

## `stat_progress.json`

Объекты `madness`, `aggression`, `rage` с полями `used`, `limit`, `remaining`. Заполняется из `/api/me` и вкладки персонажа.

## Секреты

| Файл | Содержимое |
|------|------------|
| `token.txt` | Одна строка JWT |
| `telegram.json` | `api_id`, `api_hash`, `phone`, опционально `bot` |
| `init_data.txt` | Одна строка initData |
| `tdlib/` | Каталог сессии TDLib |
| `pvp_energy_refills.json` | больше не используется: лимит пилюль берётся из валюты `refillPrice`, не из файла |

Файла `friends.json` в приложении **нет**: друзья — через API в рантайме, без отдельной книги на диске.

## Запись на диск

- `BossStore` пишет конфиг и часть файлов напрямую (`writeText`).
- Движок (`Drops.kt`, `Sides.kt`, `CatalogScan.kt`) для части JSON использует запись во временный `имя.tmp` с последующей заменой.