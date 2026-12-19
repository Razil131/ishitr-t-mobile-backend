# ⚙️ Т-мобайл: Backend

[![Status](https://img.shields.io/badge/Status-Готово-green)]()
[![Java](https://img.shields.io/badge/Java-26-blue)]()
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.1.1-green)]()
[![PostgreSQL](https://img.shields.io/badge/PostgreSQL-16-blue)]()
[![Kafka](https://img.shields.io/badge/Kafka-Event%20Driven-black)]()

> Основной REST - микросервис экосистемы Т-мобайл. Отвечает за авторизацию по номеру телефона, управление семейными группами, лимитами и расчётными периодами, обработку событий потребления из Kafka, статистику, прогнозы и историю изменений.

---

## 🔗 Экосистема проекта

Backend - один из сервисов распределённой архитектуры. Связанные репозитории команды:

| Репозиторий                                                                 | Описание                                 | Ответственный  |     Статус      |
| :-------------------------------------------------------------------------- | :--------------------------------------- | :------------: | :-------------: |
| 🔗 [android-app](https://github.com/pomidorchik03/ishitr-t-mobile-android)  | Мобильное приложение (Android)           | @pomidorchik03 | 🟡 В разработке |
| 🔗 [backend](https://github.com/Razil131/ishitr-t-mobile-backend)           | Основной микросервис управления тарифами |   @Razil131    | 🟡 В разработке |
| 🔗 [generator](https://github.com/Razil131/ishitr-t-mobile-generator)       | Генератор событий потребления            |   @Razil131    |    🟢 Готово    |
| 🔗 [docs](https://github.com/shedoesacase/ishitr-t-mobile-docs)             | Документация и аналитика                 | @shedoesacase  | 🟡 В разработке |
| 🔗 [tests](https://github.com/Zandaru117/ishitr-t-mobile-tests)             | Тестирование                             |  @Zandaru117   | 🟡 В разработке |

---

## 🧩 Возможности

- ✅ **Авторизация по номеру телефона** - OTP-код, JWT access-токен и opaque refresh-токен с ротацией.
- ✅ **Семейные группы** - создание, состав, контакты для приглашения, исключение и выход участников, двухэтапная передача прав владельца (запрос → принятие / отклонение / отмена), роспуск группы.
- ✅ **Лимиты** - индивидуальные лимиты участников (трафик, минуты) и пакетное обновление лимитов группы.
- ✅ **Тарифы группы** - каталог пакетов и немедленная смена пакета с пересчётом остатка и лимитов (UC-18/BR-23).
- ✅ **Расчётные периоды** - автоматическая смена периода по виртуальному времени из Kafka, архивация статистики.
- ✅ **Потребление** - идемпотентная обработка событий, частичное списание при недостатке остатка, блокировка пользователя при исчерпании лимита; запоздалые события учитываются текущим моментом (BR-16).
- ✅ **Уведомления и аномалии** - транзакционный outbox и повторная доставка push, пороги 80% / 100% для личных лимитов и общего пакета, уведомления при снижении лимита или смене тарифа, точное скользящее 6-часовое окно аномалий и события состава группы и передачи владения (BR-05, BR-15, UC-02, UC-07…UC-12).
- ✅ **Аналитика** - статистика по дням, прогноз исчерпания пакета, история изменений группы.
- ✅ **OpenAPI** - интерактивная документация через Swagger UI.

---

## 🛠 Стек

| Слой              | Технологии                                                                   |
| :---------------- | :--------------------------------------------------------------------------- |
| Платформа         | Java 26 (toolchain), Spring Boot 4.1.1                                        |
| Web               | Spring WebMVC, Bean Validation, springdoc-openapi 2.8.5                       |
| Данные            | Spring Data JPA (Hibernate), Flyway, PostgreSQL 16                            |
| Интеграция        | Spring Kafka                                                                  |
| Безопасность      | JWT (jjwt 0.12.6), собственный `JwtAuthenticationFilter`                      |
| Сборка            | Gradle (wrapper), Lombok                                                      |

---

## 🚀 Быстрый старт

### Требования

- **JDK 26** (или настроенный toolchain - Gradle скачает нужный JDK сам).
- **Docker** и **Docker Compose** - для PostgreSQL, Kafka и Kafka UI.

### 1. Переменные окружения

```bash
cd ishitr-t-mobile-backend
cp .env.example .env
```

| Переменная          | По умолчанию                                     | Назначение                          |
| :------------------ | :----------------------------------------------- | :---------------------------------- |
| `POSTGRES_DB`       | `tmobile_db`                                     | Имя базы данных для контейнера      |
| `POSTGRES_USER`     | `postgres`                                       | Пользователь PostgreSQL             |
| `POSTGRES_PASSWORD` | `change_me_locally`                              | Пароль PostgreSQL                   |
| `JWT_SECRET`        | `t-mobile-dev-secret-key-change-in-prod-32bytes-min` | Секрет подписи JWT (мин. 32 байта) |
| `GENERATOR_API_KEY` | `change_me_locally`                              | Ключ `X-API-Key` для контейнера генератора в Compose |
| `NOTIFICATIONS_PUSH_PROVIDER` | `log`                                   | Push-провайдер: `log` или `fcm`     |
| `FCM_PROJECT_ID`    | -                                                | ID проекта Firebase для FCM HTTP v1 |
| `FCM_CREDENTIALS_LOCATION` | -                                         | Путь к JSON сервисного аккаунта Google |
| `FCM_TOPIC_PREFIX`  | `user-`                                          | Префикс топика получателя: `<префикс><user_id>` |
| `NOTIFICATIONS_DELIVERY_POLL_INTERVAL_MS` | `1000`                    | Интервал опроса outbox доставки |
| `NOTIFICATIONS_DELIVERY_BATCH_SIZE` | `20`                              | Размер пачки доставки |
| `NOTIFICATIONS_DELIVERY_LEASE_SECONDS` | `300`                         | Время аренды записи при отправке; просроченная аренда возвращает запись в обработку |
| `NOTIFICATIONS_DELIVERY_RETRY_BASE_DELAY_MS` | `1000`                 | Начальная задержка повтора |
| `NOTIFICATIONS_DELIVERY_RETRY_MAX_DELAY_MS` | `300000`                | Максимальная задержка повтора |

> ⚠️ Для локального запуска учётные данные PostgreSQL должны совпадать с `application.yml` (`postgres` / `postgres_pwd`) - Spring подключается к БД по значениям из конфигурации, а не из `.env`.

### 2. Инфраструктура

```bash
docker compose up -d
```

Поднимаются:

| Сервис    | Контейнер         | Порт              |
| :-------- | :---------------- | :---------------- |
| PostgreSQL | `tmobile_postgres` | `5432`            |
| Kafka     | `tmobile-kafka`   | `9092` (internal `29092`) |
| Kafka UI  | `tmobile-kafka-ui` | http://localhost:8081 |
| Generator | `tmobile-generator` | http://localhost:8082          |

> ⚠️ Сервис `generator` собирается из соседней директории `../generator`. Если её нет рядом с репозиторием, запускайте только инфраструктуру: `docker compose up -d postgres kafka kafka-ui`.

### 3. Запуск приложения

```bash
# Windows
.\gradlew.bat bootRun

# Linux / macOS
./gradlew bootRun
```

Flyway применит миграции автоматически, Hibernate проверит схему (`ddl-auto: validate`).

### 4. Проверка

| Что              | Адрес                                      |
| :--------------- | :----------------------------------------- |
| Health check     | http://localhost:8080/api/v1/health        |
| Swagger UI       | http://localhost:8080/swagger-ui.html      |
| Kafka UI         | http://localhost:8081                      |

---

## 🔌 API

Все эндпоинты, кроме публичных, требуют заголовок `Authorization: Bearer <access_token>`.

### Публичные эндпоинты

`/api/v1/health`, `/api/v1/auth/request-code`, `/api/v1/auth/verify-code`, `/api/v1/auth/refresh`, `/api/v1/auth/logout`.

### Авторизация - `/api/v1/auth`

| Метод | Путь           | Описание                                    |
| :---- | :------------- | :------------------------------------------ |
| POST  | `/request-code` | Запрос OTP-кода (авторегистрация)          |
| POST  | `/verify-code`  | Проверка кода, выдача пары токенов         |
| POST  | `/refresh`      | Обновление пары токенов с ротацией         |
| POST  | `/logout`       | Завершение сессии (идемпотентно)           |

Особенности локальной разработки:

- **Синтетический код подтверждения - `0000`** (реальная SMS-отправка не реализована).
- TTL кода - **180 секунд**, кулдаун повторного запроса - **60 секунд**.
- Access-токен живёт **15 минут**, refresh-токен - **30 дней**.

### Пользователи - `/api/v1/users`

| Метод | Путь      | Описание                                        |
| :---- | :-------- | :---------------------------------------------- |
| GET   | `/active`   | ID активных участников групп (для генератора) |
| GET   | `/`         | Список пользователей с группой и статусом     |
| POST  | `/`         | Создание пользователя по номеру телефона      |
| GET   | `/{userId}` | Пользователь по ID                            |
| GET   | `/me`       | Профиль текущего пользователя                 |
| PATCH | `/me`       | Обновление имени (онбординг)                  |
| GET   | `/search`   | Поиск пользователя по номеру телефона         |

### Семейные группы - `/api/v1/groups`

| Метод | Путь                              | Описание                                   |
| :---- | :-------------------------------- | :----------------------------------------- |
| GET    | `/`                               | Список групп                               |
| GET    | `/{groupId}`                      | Детали группы (ADMIN обходит проверку)     |
| POST   | `/`                               | Создание группы                            |
| POST   | `/{groupId}/members`              | Добавление участника                       |
| POST   | `/{groupId}/members/{userId}/exclude` | Исключение участника                   |
| POST   | `/{groupId}/leave`                | Выход из группы                            |
| POST   | `/{groupId}/transfer-ownership`   | Запрос на передачу прав владельца          |
| GET    | `/{groupId}/transfer-ownership/pending` | Ожидающие передачи прав              |
| POST   | `/{groupId}/transfer-ownership/{transferId}/accept` | Принятие прав владельца  |
| POST   | `/{groupId}/transfer-ownership/{transferId}/decline` | Отклонение передачи прав |
| DELETE | `/{groupId}/transfer-ownership/{transferId}` | Отмена запроса на передачу прав   |
| POST   | `/{groupId}/disband`              | Роспуск группы                             |
| GET    | `/me`                             | Активная группа текущего пользователя      |
| PUT    | `/{groupId}/members/{userId}/limits` | Индивидуальный лимит участника          |
| GET    | `/{groupId}/limits`               | Лимиты группы (с ролевой фильтрацией)      |
| PUT    | `/{groupId}/limits`               | Пакетное обновление лимитов                |
| GET    | `/{groupId}/subscription`         | Текущий пакет группы                       |
| PUT    | `/{groupId}/subscription`         | Смена пакета группы (`package_id`)         |
| GET    | `/{groupId}/periods`              | Расчётные периоды (`ACTIVE` / `ARCHIVED`)  |
| GET    | `/{groupId}/statistics`           | Статистика по дням (`period_id`, `resource_type`) |
| GET    | `/{groupId}/forecast`             | Прогноз исчерпания пакета (`resource_type`) |
| GET    | `/{groupId}/history`              | История изменений (`limit`, `offset`)      |

### Контакты - `/api/v1/contacts`

| Метод | Путь | Описание                                            |
| :---- | :--- | :-------------------------------------------------- |
| GET   | `/`  | Пользователи, доступные для приглашения в группу    |

### Каталог пакетов - `/api/v1/packages`

| Метод | Путь | Описание                                                        |
| :---- | :--- | :-------------------------------------------------------------- |
| GET   | `/`  | Каталог тарифных пакетов (`id`, `name`, `total_traffic`, `total_minutes`) |

### Тарифы - `/api/v1/tariffs`

| Метод  | Путь | Описание             |
| :----- | :--- | :------------------- |
| GET    | `/`          | Список тарифов          |
| GET    | `/{packageId}` | Тариф по ID           |
| POST   | `/`          | Создание тарифа         |
| DELETE | `/{id}`      | Удаление тарифа         |

---

## 🧭 Диагностический trace_id

- Входящий заголовок `X-Trace-Id` (символы `A-Z`, `a-z`, `0-9`, `.`, `_`, `-`; до 128 символов) сохраняется; если его нет или он некорректен, генерируется UUID.
- Значение возвращается в заголовке `X-Trace-Id` и используется в `ErrorResponse.trace_id`; сообщения об ошибках пишутся в лог с этим же `trace_id`.
- Для события потребления диагностическим идентификатором уведомления служит `event_id`: он пишется в логи отправки и в `data.trace_id` push-сообщения.

---

## 📨 Интеграция с Kafka

| Топик                | Направление | Назначение                                              |
| :------------------- | :---------- | :------------------------------------------------------ |
| `consumption-events` | consume     | События потребления от генератора (ключ - `user_id`)   |
| `time-change`        | consume     | Синхронизация виртуального времени от генератора        |

**Обработка потребления** (`ConsumptionEventListener` → `ConsumptionEventService`):

- идемпотентность по `event_id` - повторное событие игнорируется;
- события с невалидным `event_id` (не UUID), нечисловым/неположительным `amount`, неизвестным `resource_type` или некорректной меткой времени отклоняются без записи в журнал;
- частичное списание: при недостатке остатка пакета списывается `min(остаток, объём события)`;
- при исчерпании лимита пользователь блокируется (`is_blocked`);
- события без подписки или с нулевым остатком фиксируются в логах и не роняют обработку;
- запоздалые события (`event_timestamp` в прошлом) обрабатываются как текущие: расчётный период, дневная статистика и `processed_at` определяются по виртуальному времени, а исходная метка сохраняется только в `consumption_events`;
- при ошибке обработки событие логируется; повторных попыток consumer не делает, поэтому запись нужно переотправить.

**Смена периода** (`TimeSyncConsumer` → `BillingPeriodService.onTimeChange()`):

- при изменении виртуального времени выполняется прокрутка периода группы;
- статистика периода архивируется в `archived_period_usage_stats` (идемпотентно, уникальность `group_id + period_id`);
- остатки пакета сбрасываются на новый период.

---

## 🔔 Уведомления и аномалии

Пороговые проверки запускаются после фактического списания из пакета, а также после изменения лимитов и тарифа. Это покрывает исчерпание, возникшее без нового события потребления.

**Пороговые уведомления** (`ConsumptionNotificationService` → `NotificationThresholdService`):

- личный порог: уведомление получает участник и владелец группы (если владелец совпадает с участником - одно уведомление);
- общий порог: уведомление получают все активные участники группы;
- уведомление и запись outbox создаются в той же транзакции, что и списание/изменение лимита/тарифа;
- запись `notification_logs` создаётся только после успешной доставки; повторная постановка того же порога тому же получателю в том же периоде подавляется уникальным ключом outbox;
- при снижении лимита или переходе на тариф с исчерпанным остатком участник получает отдельное уведомление `LIMIT_EXCEEDED`.

**Аномальный рост** (`AnomalyDetectionService`):

- фактические списания агрегируются в `hourly_usage_stats` по часу виртуального времени;
- для трафика суммируются фактические списания `consumption_events.deducted_amount` за точное скользящее окно `[now - 6 часов, now]`; окно не обрезается на границе расчётного периода;
- аномалия фиксируется при достижении `15%` личного лимита трафика или `10%` общего объёма пакета одним потребителем;
- уведомление уходит владельцу группы; если аномалию создал сам владелец, в тексте он указывается как потребитель;
- уведомление отправляется в момент перехода окна из «нормы» в «аномалию», а не на каждое последующее событие; флаг `is_anomaly` из Kafka не используется.

**Доставка и остальные события** (`NotificationDeliveryWorker`):

- outbox `notification_deliveries` хранит `PENDING` / `PROCESSING` / `SENT`, число попыток, время следующей попытки и последнюю ошибку;
- воркер забирает пачку через `FOR UPDATE SKIP LOCKED`, отправляет push вне транзакции и возвращает запись в `PENDING` с экспоненциальной задержкой при ошибке; после успешной отправки запись становится `SENT`;
- уведомления также формируются при снижении лимита, выходе и исключении участника, запросе/принятии/отклонении/отмене/истечении передачи владения и расформировании группы;
- фоновый процесс переводит просроченные передачи владения в `EXPIRED` по виртуальному времени и уведомляет инициатора.

**Push-провайдеры** (`notifications.push.provider`):

| Значение | Поведение |
| :------- | :-------- |
| `log` (по умолчанию) | Уведомление пишется в лог; внешние запросы не выполняются |
| `fcm` | FCM HTTP v1: сервисный аккаунт Google, OAuth access token и отправка в topic `FCM_TOPIC_PREFIX + user_id` |

Для FCM задайте `FCM_PROJECT_ID`, `FCM_CREDENTIALS_LOCATION` и при необходимости `FCM_TOPIC_PREFIX`.

---

## 🗄 База данных

- Миграции - Flyway:
  - [V1__init_schema.sql](src/main/resources/db/migration/V1__init_schema.sql) - **17 таблиц** и enum-типы;
  - [V2__group_name_member_left_at_ownership_transfers.sql](src/main/resources/db/migration/V2__group_name_member_left_at_ownership_transfers.sql) - таблица `ownership_transfers`, название группы, `left_at` у участника и значение `PACKAGE_CHANGED` в `E_ACTION_TYPE`;
  - [V3__notifications_integrity_and_defaults.sql](src/main/resources/db/migration/V3__notifications_integrity_and_defaults.sql) - уникальные индексы порогов/логов, пороги по умолчанию, outbox доставки и фактическое списанное количество для точного окна аномалий;
- Схема проверяется Hibernate при старте (`ddl-auto: validate`), поэтому миграции и entity должны совпадать.
- Источник истины по схеме - [Data_Dictionary.md](https://github.com/shedoesacase/ishitr-t-mobile-docs/blob/main/02_Database/Data_Dictionary.md).

---

## 🧪 Тесты

```bash
.\gradlew.bat test      # Windows
./gradlew test          # Linux / macOS
```

В проекте **48** тестовых классов, повторяющих структуру `main` (`auth`, `groups`, `consumption`, `notifications`, `clock`, `audit`, `users`, `tariffs`, `config`, `exception`, `shared`).

---

## 📚 Документация

| Документ | Описание |
| :------- | :------- |
| [📱 Mobile_App_API.yaml](https://github.com/shedoesacase/ishitr-t-mobile-docs/blob/main/04_API/Mobile_App_API.yaml) | Контракт API для мобильного приложения - основной источник истины для backend |
| [🔌 Backend_Core_API.yaml](https://github.com/shedoesacase/ishitr-t-mobile-docs/blob/main/05_Generator/API/Backend_Core_API.yaml) | Внутренний контракт бэкенда |
| [📨 Broker_Events_Contract.yaml](https://github.com/shedoesacase/ishitr-t-mobile-docs/blob/main/05_Generator/API/Broker_Events_Contract.yaml) | Схемы сообщений Kafka |
| [🏛 Data_Dictionary.md](https://github.com/shedoesacase/ishitr-t-mobile-docs/blob/main/02_Database/Data_Dictionary.md) | Словарь данных и связи таблиц |
| [📄 Business_Requirements.md](https://github.com/shedoesacase/ishitr-t-mobile-docs/blob/main/01_Requirements/Business_Requirements.md) | Бизнес-требования и правила |
