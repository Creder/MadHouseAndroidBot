# MadHouseAndroidBot

## Сборка

1. Установи [Android Studio](https://developer.android.com/studio) и SDK **36** (Android 16).
2. Создай `android/local.properties`:

```properties
sdk.dir=C\:\\Users\\YOU\\AppData\\Local\\Android\\Sdk
```

3. Сборка:

```text
cd android
.\gradlew.bat assembleDebug
```

APK: `app/build/outputs/apk/debug/app-debug.apk`.

`org.gradle.java.home` в `gradle.properties` указывает на JDK 21. При необходимости поправь путь.

## Ошибка 403 при синхронизации Gradle

Часто это блокировка `dl.google.com` или `plugins.gradle.org`. В `settings.gradle.kts` уже стоят зеркала Aliyun **перед** официальными репозиториями.

## Фон и выключенный экран

- Кнопка **Старт** поднимает `BotService` (foreground + `PARTIAL_WAKE_LOCK`).
- Разреши уведомления и «без ограничений» по батарее (диалог при старте).

## Движок боя

Цикл боссов, HTTP и SignalR — **Kotlin** (`BossRunner`). Python/Chaquopy **не используются**.

Перед **Старт** через **Настройки** импортируй:

1. `boss_clicker.json`
2. `boss_drops.json`
3. При необходимости **Ключ** (`token.txt`)

### Ключ игры (JWT)

Игра выдаёт ключ примерно на сутки. Варианты:

| Способ | Что нужно |
|--------|-----------|
| Импорт | `token.txt` (кнопка «Ключ») — пока JWT свежий |
| Автовход | `telegram.json` в `files` (`api_id`, `api_hash`, `phone`) — TDLib, один раз код в диалоге на экране |
| Вручную | `init_data.txt` (одна строка initData) — редкий обходной путь |

**Старый `telegram.session` (Telethon с ПК) на телефоне больше не читается.** Сессия Telegram хранится в `files/tdlib/`.

Пример `telegram.json`:

```json
{
  "api_id": 12345,
  "api_hash": "ваш_hash",
  "phone": "+79990000000",
  "bot": "imadhouse_bot"
}
```

`api_id` / `api_hash` — с [my.telegram.org](https://my.telegram.org), это не пароль от аккаунта.

## Данные на телефоне

Внутреннее хранилище: Device Explorer → `data/data/madhouse.bot/files/` (то же, что `/data/user/0/.../files` в логах).