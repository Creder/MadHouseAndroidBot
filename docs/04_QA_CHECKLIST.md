# QA checklist (Android)

После правок в `BossRunner`, `BossStore`, `GameApi`, `BattleHub` или UI.

## Автотесты

В репозитории нет `androidTest` / JVM-тестов. При добавлении — приоритет: парсинг `boss_clicker.json`, формула work id, `parseUtc`, разбор кадра SignalR.

## Auth и токен

- [ ] Первый вход: Telegram (`api_id`, `api_hash`, `phone`) + код в диалоге
- [ ] Импорт `token.txt` при свежем JWT
- [ ] 401 во время боя → renew без ручной вставки
- [ ] Отмена диалога Telegram не вешает приложение

## Боссы и бой

- [ ] Очередь по `bosses[]`, solo и invites
- [ ] `invite_wait_seconds`, `accept_from`, `accept_from_invite`
- [ ] Медкиты: use / prevent_death / buy / тип heal_10 vs heal_full / валюта gold vs pills
- [ ] Бой без медкитов до settle (`boss.room.settled` / неактивный `boss.room.state`)
- [ ] Режимы `stop` на строке босса
- [ ] Изменение глобальных настроек при работающем сервисе

## Работы и снаряжение

- [ ] Отмеченные `work_ids` после боя
- [ ] `upgrade_weapons` / `upgrade_pets` между боями

## Друзья и персонаж

- [ ] `befriend: yes` — заявки после боя, лог канала Friend
- [ ] Скан боссов обновляет `boss_drops.json`
- [ ] Карточка босса обновляет лут сразу после боя, без захода на «Заначки»
- [ ] Вкладка персонажа, кнопка обновления счётчиков с `/api/me` → `stat_progress.json`

## Казино, муты, PvP, тайник

- [ ] Вкладки не падают при включённых флагах в JSON
- [ ] Логи в UI для dice / mutagen / pvp / work / gear

## Сервис и устройство

- [ ] Старт → уведомление, wake lock, цикл при погашенном экране (с исключением по батарее)
- [ ] Под MadHouse виден текущий шаг: бой / PVP / казино / прокачка / жду
- [ ] Уникальный дроп с босса → системное уведомление, не только лог «Дроп»
- [ ] Стоп из UI и из уведомления
- [ ] `onTaskRemoved` — перезапуск сервиса, если бот был включён
- [ ] HTTP 500 / таймаут — сообщение в лог, без падения процесса

## Сборка

- [ ] `cd android && .\gradlew.bat assembleDebug`