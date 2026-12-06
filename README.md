# ⚙️ Т-мобайл: Backend

[![Status](https://img.shields.io/badge/Status-In%20Progress-yellow)]()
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
- ✅ **Семейные группы** - создание, состав, исключение и выход участников, двухэтапная передача прав владельца, роспуск группы.
- ✅ **Лимиты** - индивидуальные лимиты участников (трафик, минуты) и пакетное обновление лимитов группы.
- ✅ **Расчётные периоды** - автоматическая смена периода по виртуальному времени из Kafka, архивация статистики.
- ✅ **Потребление** - идемпотентная обработка событий, частичное списание при недостатке остатка, блокировка пользователя при исчерпании лимита.
- ✅ **Аналитика** - статистика по дням, прогноз исчерпания пакета, история изменений группы (audit log).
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
| GET   | `/active` | ID активных участников групп (для генератора)  |
| GET   | `/`       | Список пользователей с группой и статусом      |
| GET   | `/me`     | Профиль текущего пользователя                  |
| PATCH | `/me`     | Обновление имени (онбординг)                   |
| GET   | `/search` | Поиск пользователя по номеру телефона          |

### Семейные группы - `/api/v1/groups`

| Метод | Путь                              | Описание                                   |
| :---- | :-------------------------------- | :----------------------------------------- |
| GET   | `/`                               | Список групп                               |
| GET   | `/{groupId}`                      | Детали группы (ADMIN обходит проверку)     |
| POST  | `/`                               | Создание группы                            |
| POST  | `/{groupId}/members`              | Добавление участника                       |
| POST  | `/{groupId}/members/{userId}/exclude` | Исключение участника                   |
| POST  | `/{groupId}/leave`                | Выход из группы                            |
| POST  | `/{groupId}/transfer`             | Инициирование передачи прав владельца      |
| POST  | `/{groupId}/transfer/accept`      | Принятие прав владельца                    |
| POST  | `/{groupId}/disband`              | Роспуск группы                             |
| GET   | `/me`                             | Активная группа текущего пользователя      |
| GET   | `/contacts`                       | Контакты, доступные для приглашения        |
| PUT   | `/{groupId}/members/{userId}/limits` | Индивидуальный лимит участника          |
| GET   | `/{groupId}/limits`               | Лимиты группы (с ролевой фильтрацией)      |
| PUT   | `/{groupId}/limits`               | Пакетное обновление лимитов                |
| GET   | `/{groupId}/periods`              | Расчётные периоды (`ACTIVE` / `ARCHIVED`)  |
| GET   | `/{groupId}/statistics`           | Статистика по дням (`period_id`, `resource_type`) |
| GET   | `/{groupId}/forecast`             | Прогноз исчерпания пакета (`resource_type`) |
| GET   | `/{groupId}/history`              | История изменений (`limit`, `offset`)      |

### Тарифы - `/api/v1/tariffs`

| Метод  | Путь | Описание             |
| :----- | :--- | :------------------- |
| GET    | `/`  | Список тарифов        |
| POST   | `/`  | Создание тарифа       |
| DELETE | `/{id}` | Удаление тарифа    |

---

## 📨 Интеграция с Kafka

| Топик                | Направление | Назначение                                              |
| :------------------- | :---------- | :------------------------------------------------------ |
| `consumption-events` | consume     | События потребления от генератора (ключ - `user_id`)   |
| `time-change`        | consume     | Синхронизация виртуального времени от генератора        |

**Обработка потребления** (`ConsumptionEventListener` → `ConsumptionEventService`):

- идемпотентность по `event_id` - повторное событие игнорируется;
- частичное списание: при недостатке остатка пакета списывается `min(остаток, объём события)`;
- при исчерпании лимита пользователь блокируется (`is_blocked`);
- события без подписки или с нулевым остатком фиксируются в логах и не роняют обработку.

**Смена периода** (`TimeSyncConsumer` → `BillingPeriodService.onTimeChange()`):

- при изменении виртуального времени выполняется прокрутка периода группы;
- статистика периода архивируется в `archived_period_usage_stats` (идемпотентно, уникальность `group_id + period_id`);
- остатки пакета сбрасываются на новый период.

---

## 🗄 База данных

- Миграции - Flyway: [V1__init_schema.sql](src/main/resources/db/migration/V1__init_schema.sql) создаёт **17 таблиц** и enum-типы.
- Схема проверяется Hibernate при старте (`ddl-auto: validate`), поэтому миграции и entity должны совпадать.
- Источник истины по схеме - [Data_Dictionary.md](https://github.com/shedoesacase/ishitr-t-mobile-docs/blob/main/02_Database/Data_Dictionary.md).
---

## 🧪 Тесты

```bash
.\gradlew.bat test      # Windows
./gradlew test          # Linux / macOS
```

В проекте **33** тестовых класса, повторяющих структуру `main` (`auth`, `groups`, `consumption`, `clock`, `audit`, `users`, `exception`, `shared`). Покрыты сервисы, контроллеры, DTO, security-фильтр и обработка событий.

---

## 📚 Документация

| Документ | Описание |
| :------- | :------- |
| [📱 Mobile_App_API.yaml](https://github.com/shedoesacase/ishitr-t-mobile-docs/blob/main/04_API/Mobile_App_API.yaml) | Контракт API для мобильного приложения - основной источник истины для backend |
| [🔌 Backend_Core_API.yaml](https://github.com/shedoesacase/ishitr-t-mobile-docs/blob/main/05_Generator/API/Backend_Core_API.yaml) | Внутренний контракт бэкенда |
| [📨 Broker_Events_Contract.yaml](https://github.com/shedoesacase/ishitr-t-mobile-docs/blob/main/05_Generator/API/Broker_Events_Contract.yaml) | Схемы сообщений Kafka |
| [🏛 Data_Dictionary.md](https://github.com/shedoesacase/ishitr-t-mobile-docs/blob/main/02_Database/Data_Dictionary.md) | Словарь данных и связи таблиц |
| [📄 Business_Requirements.md](https://github.com/shedoesacase/ishitr-t-mobile-docs/blob/main/01_Requirements/Business_Requirements.md) | Бизнес-требования и правила |
