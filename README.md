# Сервис бронирования аудиторий и переговорок

Backend на Kotlin и Spring Boot. Участники подают заявки на бронирование, админы одобряют их или бронируют аудитории напрямую. Помещения, профили и бронирования хранятся в отдельных базах PostgreSQL. Сервисы общаются по gRPC, а история обновляется из событий Kafka.

- [Клиент для Android и iOS](#клиент-для-android-и-ios)
- [Запуск](#запуск)
- [Микросервисы](#микросервисы)
- [REST API](#rest-api)
- [Переменные окружения](#переменные-окружения)
- [Схема PostgreSQL](#схема-postgresql)
- [Команды и тесты](#команды-и-тесты)

## Клиент для Android и iOS

«Сервис бронирования» подключается к этому backend. В приложении можно посмотреть расписание, подать и одобрить заявку, забронировать помещение напрямую или отменить бронь. На экране входа нужны логин и пароль. Адрес сервера задаётся через шестерёнку в правом верхнем углу. После сохранения клиент запоминает адрес между запусками.

### Аудитории и фотографии

Администратор добавляет помещение кнопкой «Добавить аудиторию» в каталоге.
После создания открывается расписание новой аудитории. В нём можно выбрать
фотографию из системной галереи, загрузить её и удалить с подтверждением.
Участники видят галерею и могут открыть фотографию крупнее.

В галерее до пяти фотографий. Мобильный клиент учитывает ориентацию снимка,
уменьшает его до 1600 пикселей по длинной стороне и отправляет JPEG.
Сервер принимает JPEG и PNG до 2 МБ и проверяет содержимое изображения.
Фотографии хранятся в PostgreSQL сервиса помещений и сохраняются после
перезапуска контейнеров. При удалении помещения удаляются и его фотографии.

Для локального обновления нужны новые версии room-service, booking-service
и мобильного приложения. Таблицу фотографий создаст миграция Flyway.

```bash
docker compose up -d --build room-service booking-service
```

REST-маршруты галереи

| Метод | Путь | Доступ |
| --- | --- | --- |
| GET | /api/rooms/{roomId}/photos | Список ID и относительных URL фотографий |
| GET | /api/rooms/{roomId}/photos/{id} | Содержимое JPEG или PNG |
| POST | /api/rooms/{roomId}/photos | Администратор, multipart-поле file |
| DELETE | /api/rooms/{roomId}/photos/{id} | Администратор |

Создание помещения через POST /api/rooms также требует авторизации администратора.

### Подготовить backend и аккаунты

1. Выполни [запуск backend](#запуск) из этой версии проекта. Оставь `APP_TIME_ZONE=Europe/Moscow`, в этой зоне клиент показывает расписание и проверяет время формы.
2. Открой Swagger UI, нажми **Authorize** и введи `USER_ADMIN_API_KEY` из локального `.env`. Через `POST /api/rooms` создай помещение. Пример тела запроса — `{"name":"Аудитория 214","capacity":24,"description":"Проектор и доска"}`. [Swagger UI](http://localhost:8080/swagger-ui/index.html)
3. Через `POST /api/users` создай участника с именем и уникальным email. Посмотри ID участника и администратора через `GET /api/users`. Для каждого задай пароль от 12 символов через `PUT /api/users/{id}/password`, передав JSON с полем `password`. Для входа используй email профиля и этот пароль.

Для локального показа можно включить логины `admin` и `client`. Укажи email соответствующих профилей в `USER_DEMO_ADMIN_EMAIL` и `USER_DEMO_CLIENT_EMAIL` в локальном `.env`, пересоздай контейнер сервиса пользователей и задай пароли через тот же маршрут. В этом режиме для этих профилей можно установить пароли `admin` и `client` соответственно. На сервере с общим доступом оставь обе переменные пустыми.

| Где запущен клиент | Адрес сервера |
| --- | --- |
| Android Emulator | `http://10.0.2.2:8080` |
| iOS Simulator | `http://localhost:8080` |
| Телефон в той же сети, что и Mac | `http://<LAN-IP-адрес-Mac>:8080` |
| Backend на сервере | Публичный адрес вида `https://booking.example.org` |

Указывай базовый адрес без конечного `/api`. При другом `APP_PORT` подставь его в адрес. Для телефона с локальным backend укажи LAN-IP Mac в `APP_BIND_ADDRESS` в `.env`, повтори `make run` и подключи телефон к той же сети. На iPhone разреши доступ приложения к локальной сети. HTTP подходит для локальной проверки Debug-сборок. Release-сборки требуют HTTPS с доверенным сертификатом.

### Android

Открой папку `mobile` как отдельный Gradle-проект в Android Studio с поддержкой AGP 8.10. Нужны JDK 21, Gradle 8.12, Android SDK Platform 36 и эмулятор или телефон с Android 8.0+. Выбери модуль приложения и запусти конфигурацию Debug. Для сборки из корня репозитория запусти Gradle Wrapper

```bash
./gradlew -p mobile assembleDebug
```

APK появится в `mobile/build/outputs/apk/debug/`.

Для устройства, на котором доступен ADB, можно пробросить локальный порт командой `adb reverse tcp:8080 tcp:8080` и указать в приложении `http://127.0.0.1:8080`.

### iOS

Нужны macOS, полный Xcode с установленным iOS Simulator runtime и JDK 21. Открой `mobile/iosApp/Booking.xcodeproj`, выбери схему **Booking**, iPhone Simulator и нажми **Run**. Xcode вызывает Gradle Wrapper и подключает Kotlin-фреймворк `BookingKit`. Если установлено несколько Xcode, выбери нужный в **Xcode → Settings → Locations → Command Line Tools**. Для запуска на iPhone с iOS 15+ выбери свою Team в **Signing & Capabilities**. При конфликте идентификатора задай уникальный `PRODUCT_BUNDLE_IDENTIFIER` в `Booking.xcconfig`.

Сценарии проверены в Xcode 27.3 на симуляторе iPhone 18 Pro с iOS 27.3. [Скриншоты iOS](screens/ios/README.md)

### Сценарии и устройство клиента

Шаги проверки и пример долгой операции с ошибкой описаны в сценариях. [Пользовательские сценарии](USE_CASES.md) · [Скриншоты клиента](screens/)

В `mobile/src/commonMain` находятся Compose-экраны, `BookingViewModel`, проверка формы, REST-контракт и обработка ошибок. Экран вызывает действие модели, модель меняет состояние, а Compose обновляет интерфейс. Android использует OkHttp, iOS — Darwin. На Android `ViewModel` сохраняет экран, черновик и текущую операцию при повороте. Клиент очищает пароль после входа и держит токен сессии в памяти до выхода или завершения процесса. Сессия на сервере действует до 8 часов. Смена пароля и деактивация профиля завершают его сессии.

## Запуск

Нужны `make`, OpenSSL и запущенный Docker с Docker Compose. Для первого запуска операций с правами сгенерируй персональный ключ командой `openssl rand -hex 32` и запиши его в `USER_ADMIN_API_KEY` в локальном `.env`. Запусти backend из корня проекта.

```bash
make run
```

Команда подготавливает локальные mTLS-сертификаты и секрет для HMAC, собирает образы трёх приложений и ждёт готовности контейнеров. Flyway применяет миграции при запуске сервисов. `users-db-init` создаёт базу `users` с собственной ролью как на чистой установке, так и при обновлении существующего тома. `make down` сохраняет данные PostgreSQL, Kafka и материалы в `USER_SECURITY_DIR`.

- Swagger UI для ручной проверки запросов. [Открыть Swagger UI](http://localhost:8080/swagger-ui/index.html)
- Спецификация OpenAPI в JSON. [Открыть спецификацию](http://localhost:8080/v3/api-docs)
- Корневой адрес REST API при настройках по умолчанию. [Получить список помещений](http://localhost:8080/api/rooms)

1. Открой Swagger UI, нажми **Authorize** и вставь ключ админа. Создай аудиторию через `POST /api/rooms`, а участника через `POST /api/users`. Сохрани `apiKey` из ответа и передай его участнику.
2. С ключом участника вызови `POST /api/booking-requests`, указав `roomId` созданной аудитории и время. Ответ содержит ID заявки.
3. С ключом админа вызови `POST /api/booking-requests/{id}/approve` и открой расписание. Бронь появится на имя участника. Для прямого бронирования на имя админа используй `POST /api/bookings`.

Ключ админа читается при создании первого админа. Если `USER_ADMIN_API_KEY` пуст или настроенный email уже принадлежит участнику, `user-service` пишет предупреждение и запускается. Для смены ключа действующего админа укажи его email в `USER_ADMIN_EMAIL`, новый ключ в `USER_ADMIN_API_KEY` и запусти `user-service` с `USER_ADMIN_ROTATE_KEY=true`. После успешной ротации верни флаг в `false`.

## Микросервисы

| Компонент | За что отвечает | Интерфейсы и данные |
| --- | --- | --- |
| `booking-service` | Принимает все REST-запросы. Проверяет права, управляет заявками и бронями, строит расписание, координирует удаление помещений и ведёт историю | REST и Swagger на порту контейнера `8080`, gRPC-клиенты каталогов помещений и пользователей, база `booking`, Kafka |
| `room-service` | Владеет каталогом помещений. Возвращает список и карточку помещения, создаёт, обновляет и удаляет записи каталога | Внутренний gRPC на `room-service:9090`, база `rooms` |
| `user-service` | Владеет профилями, ролями и хешами API-ключей. Подтверждает личность для защищённых запросов | Внутренний gRPC с mTLS на `user-service:9091`, база `users` |
| `contracts` | Содержит исходные Protobuf-контракты и общие Kotlin-типы. Gradle генерирует gRPC-клиенты и серверные интерфейсы при сборке | Библиотека Gradle. [Контракт RoomCatalog](contracts/src/main/proto/rooms.proto), [контракт UserCatalog](contracts/src/main/proto/users.proto) |

```mermaid
flowchart LR
    Client["Клиент / Swagger UI"] -->|REST| Booking["booking-service"]
    Booking -->|gRPC| Rooms["room-service"]
    Booking -->|gRPC с mTLS| Users["user-service"]
    Booking --> BookingDb[("PostgreSQL · booking")]
    Rooms --> RoomsDb[("PostgreSQL · rooms")]
    Users --> UsersDb[("PostgreSQL · users")]
    Booking -->|События подтверждения и отмены| Kafka["Kafka"]
    Kafka -->|Обновление истории| Booking
```

### Внутренний gRPC

#### RoomCatalog

Операции с помещениями входят в `booking.rooms.v1.RoomCatalog`. `RoomData` содержит `name`, `capacity` и `description`. `RoomDetails` содержит `id` и вложенный `RoomData`.

| RPC | Запрос | Ответ |
| --- | --- | --- |
| `ListRooms` | Пустое сообщение | `ListRoomsResponse` со списком `RoomDetails` |
| `GetRoom` | `RoomId` с `id` | `RoomDetails` |
| `CreateRoom` | `RoomData` | `RoomDetails` с новым `id` |
| `UpdateRoom` | `UpdateRoomRequest` с `id` и `data` | Обновлённый `RoomDetails` |
| `DeleteRoom` | `RoomId` с `id` | Пустое сообщение. Повторное удаление того же ID успешно |

При `UNAVAILABLE` или `DEADLINE_EXCEEDED` клиент делает одну повторную попытку для `ListRooms`, `GetRoom` и идемпотентного `DeleteRoom`.

#### UserCatalog

`booking.users.v1.UserCatalog` работает внутри сети Compose. `user-service` принимает вызовы каталога от сертификата `booking-service`, а сертификат `user-health` даёт доступ к стандартному `grpc.health.v1.Health`. Readiness возвращает `SERVING` после успешного обращения к PostgreSQL. Внешние клиенты обращаются к `booking-service` по REST. [Protobuf-контракт UserCatalog](contracts/src/main/proto/users.proto)

| RPC | Запрос | Ответ |
| --- | --- | --- |
| `ResolveActor` | `ResolveActorRequest` с API-ключом | `Actor` с `id`, `name` и `role` активного пользователя. Неверный ключ или неактивный владелец дают `UNAUTHENTICATED` |
| `GetUser` | `UserId` с `id` | `UserProfile` с текущим состоянием профиля |
| `ListUsers` | `ListUsersRequest` с номером страницы или курсором `after_id` | `ListUsersResponse` со списком профилей и курсором следующей страницы |
| `CreateUser` | `UserData` с `name`, `email` и необязательным `idempotency_key` | `CreatedUser` с профилем участника и его API-ключом |
| `UpdateUser` | `UpdateUserRequest` с `id`, `data` и текущим `expected_version` | Обновлённый `UserProfile` |
| `DeactivateUser` | `UserId` с `id` | Пустой ответ. Повторный вызов для деактивированного участника успешен |
| `RotateUserKey` | `UserId` с `id` активного участника | `CreatedUser` с новым ключом. Предыдущий ключ перестаёт действовать |

`booking-service` вызывает `ResolveActor` на каждом защищённом запросе. При одобрении он вызывает `GetUser` для проверки активности автора заявки и получения его имени. При `UNAVAILABLE` или `DEADLINE_EXCEEDED` клиент повторяет чтение, деактивацию и создание с ключом идемпотентности один раз. Дедлайны обоих каталогов по умолчанию равны 1000 мс, пауза перед повтором — 100 мс.

`user-service` ограничивает SQL-транзакцию меньшим из оставшегося дедлайна RPC и `USER_DB_BUDGET_MS`. При отмене RPC сервис отправляет PostgreSQL сигнал отмены и проверяет дедлайн непосредственно перед commit. Если результат commit неизвестен из-за разрыва связи, запрос создания можно повторить с тем же ключом идемпотентности. [Тайм-ауты PostgreSQL 17](https://www.postgresql.org/docs/17/runtime-config-client.html)

### Бронирование, Kafka и удаление помещений

1. При прямом бронировании и при одобрении заявки `booking-service` проверяет входные данные и запрашивает помещение по gRPC. Затем берёт транзакционную блокировку по ID помещения в базе `booking`, проверяет пересечения и записывает бронь. При одобрении в этой же транзакции он помечает заявку как `APPROVED`.
2. Создание и отмена сохраняют событие в `booking_outbox` через JDBC в той же транзакции, что и изменение брони. Фоновая корутина читает записи через R2DBC как `Flow` по возрастанию ID. Размер порции задаёт `BOOKING_OUTBOX_BATCH_SIZE`. Она отправляет записи в Kafka с ID брони в качестве ключа и удаляет каждую запись через R2DBC после подтверждения Kafka.
3. Kafka-обработчик обновляет `booking_history`. По умолчанию он читает топик `booking-events-v1` в группе `booking-history-v1`. Повторная доставка безопасна, а опоздавшее подтверждение не меняет статус `CANCELLED`. Некорректный JSON направляется в топик событий с суффиксом `.DLT`.
4. Удаление помещения использует ту же блокировку, что и создание брони. Если у помещения есть записи в `bookings`, API возвращает `409`. Иначе сервис сначала сохраняет отметку в `room_deletions`, затем удаляет помещение по gRPC. При сбое после записи отметки фоновая корутина завершает удаление после восстановления связи.

При остановке REST и gRPC дают активным запросам время завершиться. Фоновые задачи заканчивают текущую работу в пределах окна остановки, а незавершённая публикация или обработка продолжается из PostgreSQL либо Kafka после перезапуска.

## REST API

Базовый адрес по умолчанию — `http://localhost:8080`. Для запросов с телом передавай `Content-Type: application/json`. Имена полей чувствительны к регистру. Неизвестные поля JSON отклоняются. Успешные запросы на создание возвращают `201` и заголовок `Location` с путём к ресурсу, а запросы на удаление и отмену возвращают `204` с пустым телом.

### Помещения

| Метод и путь | Что принимает | Что возвращает | Ошибки операции |
| --- | --- | --- | --- |
| `GET /api/rooms` | Без параметров и тела | `200` и массив [Room](#room), отсортированный по возрастанию `id`. Пустой каталог возвращает `[]` | `502`, `503`, `504` |
| `GET /api/rooms/{id}` | `id` помещения в пути, целое 64-битное число | `200` и [Room](#room) | `400`, `404`, `502`, `503`, `504` |
| `POST /api/rooms` | JSON [RoomRequest](#roomrequest) | `201`, [Room](#room), `Location: /api/rooms/{id}` | `400`, `415`, `502`, `503`, `504` |
| `PUT /api/rooms/{id}` | `id` в пути и JSON [RoomRequest](#roomrequest) | `200` и обновлённый [Room](#room). Переданные данные целиком заменяют прежние, пропущенное `description` становится пустой строкой | `400`, `404`, `415`, `502`, `503`, `504` |
| `DELETE /api/rooms/{id}` | `id` в пути | `204` без тела | `400`, `404`, `409` при наличии бронирований, `500`, `502`, `503`, `504` |

#### RoomRequest

| Поле | Тип | Обязательное | Правило |
| --- | --- | --- | --- |
| `name` | Строка | Да | Название помещения до 100 символов. Пустые и пробельные строки отклоняются |
| `capacity` | Целое число | Да | Вместимость, строго больше нуля |
| `description` | Строка | Нет | Описание до 1000 символов. Значение по умолчанию — `""` |

```json
{
  "name": "Аудитория 101",
  "capacity": 20,
  "description": "Проектор и доска"
}
```

#### Room

Объект ответа содержит `id` целого 64-битного типа, который создаёт база, и поля `name`, `capacity`, `description`.

```json
{
  "id": 1,
  "name": "Аудитория 101",
  "capacity": 20,
  "description": "Проектор и доска"
}
```

### Бронирования и расписание

| Метод и путь | Что принимает | Что возвращает | Ошибки операции |
| --- | --- | --- | --- |
| `GET /api/rooms/{id}/bookings` | `id` помещения в пути и обязательный query-параметр `date` в формате `YYYY-MM-DD` | `200` и массив [Booking](#booking). Возвращает брони, пересекающие выбранный день, в порядке `startTime`, затем `id`. Свободный день возвращает `[]` | `400`, `404` при отсутствии помещения, `500`, `502`, `503`, `504` |
| `GET /api/bookings/{id}` | `id` брони в пути | `200` и [Booking](#booking) | `400`, `404` для отсутствующей или отменённой брони, `500` |
| `POST /api/bookings` | Ключ админа и JSON [BookingRequest](#bookingrequest) | `201`, [Booking](#booking) на имя админа, `Location: /api/bookings/{id}` | `400`, `401`, `403`, `404` при отсутствии помещения, `409` при пересечении, `415`, `500`, `502`, `503`, `504` |
| `DELETE /api/bookings/{id}` | Ключ владельца брони или админа и `id` брони в пути | `204` без тела. Отменённая бронь исчезает из расписания, её статус в истории обновляется через Kafka | `400`, `401`, `403`, `404` для отсутствующей или уже отменённой брони, `500`, `502`, `503`, `504` |
| `GET /api/bookings/history` | Необязательный query-параметр `page`, целое число от `0`. По умолчанию `0` | `200` и [BookingHistoryPage](#bookinghistorypage) | `400` при некорректном номере страницы, `500` |

Пример запроса расписания — `GET /api/rooms/1/bookings?date=2030-01-02`. Бронь, продолжающаяся после полуночи, попадёт в расписание обоих дней. Если бронь заканчивается ровно в полночь, следующий день её не включает. Соседние брони с общей границей по времени разрешены.

#### BookingRequest

Все поля обязательны.

| Поле | Тип | Правило |
| --- | --- | --- |
| `roomId` | Целое 64-битное число | Положительный ID существующего помещения |
| `title` | Строка | Название встречи до 200 символов. Пустые и пробельные строки отклоняются |
| `startTime` | Строка с локальной датой и временем | Начало брони, которое не может быть раньше текущего времени приложения |
| `endTime` | Строка с локальной датой и временем | Окончание строго позже начала |

Передавай `startTime` и `endTime` без суффикса зоны или смещения в формате `YYYY-MM-DDTHH:mm:ss`. При необходимости добавь дробную часть секунды с точностью до микросекунд. Приложение трактует значения в зоне `APP_TIME_ZONE`, по умолчанию `Europe/Moscow`.

```json
{
  "roomId": 1,
  "title": "Семинар",
  "startTime": "2030-01-02T10:00:00",
  "endTime": "2030-01-02T11:00:00"
}
```

#### Booking

Ответ содержит `id`, поля `BookingRequest`, `userId` владельца и его имя в `bookedBy` на момент подтверждения. Для броней из прежней схемы `userId` равен `null`, а отменить их может админ. Клиенты передают ключ в `Authorization: Bearer <ключ>` и удаляют `bookedBy` из входного JSON.

```json
{
  "id": 42,
  "userId": 2,
  "roomId": 1,
  "bookedBy": "Алексей",
  "title": "Семинар",
  "startTime": "2030-01-02T10:00:00",
  "endTime": "2030-01-02T11:00:00"
}
```

#### BookingHistoryPage

История включает подтверждённые и отменённые брони, по одной записи на ID. Записи отсортированы по убыванию ID брони. После создания или отмены статус появится в истории, когда обработчик прочитает событие Kafka.

| Поле | Тип | Значение |
| --- | --- | --- |
| `content` | Массив объектов | До `size` записей. Каждая содержит `booking` с полями [Booking](#booking), `status` со значением `CONFIRMED` или `CANCELLED` и `changedAt` с моментом смены статуса в UTC |
| `page` | Целое число | Номер возвращённой страницы, начиная с `0` |
| `size` | Целое число | Максимальное число записей на страницу. По умолчанию `10`, настраивается через `BOOKING_HISTORY_PAGE_SIZE` |
| `hasNext` | Логическое значение | Есть ли следующая страница |

Страница за пределами истории возвращает `200`, `content: []` и `hasNext: false`.

```json
{
  "content": [
    {
      "booking": {
        "id": 42,
        "userId": 2,
        "roomId": 1,
        "bookedBy": "Алексей",
        "title": "Семинар",
        "startTime": "2030-01-02T10:00:00",
        "endTime": "2030-01-02T11:00:00"
      },
      "status": "CONFIRMED",
      "changedAt": "2026-11-19T12:00:00Z"
    }
  ],
  "page": 0,
  "size": 10,
  "hasNext": false
}
```

### Пользователи

Для этих маршрутов передавай `Authorization: Bearer <ключ>`. Создание и ротация возвращают персональный ключ активного участника. После деактивации профиль остаётся в справочнике, а его ключ перестаёт действовать.

`POST /api/auth/login` принимает JSON с полями `login` и `password`. При успехе возвращает `200` с полями `actor` и `token`. Токен сессии передаётся в том же заголовке `Authorization`. При ошибке входа сервер возвращает `401`.

| Метод и путь | Что принимает | Что возвращает | Ошибки операции |
| --- | --- | --- | --- |
| `POST /api/users` | Ключ админа, JSON [UserBody](#userbody) и необязательный заголовок `Idempotency-Key` в формате UUID | `201`, объект с полями `user` и `apiKey`, заголовок `Location` с адресом профиля | `400`, `401`, `403`, `409` при занятом email или несовместимом повторе |
| `GET /api/users/{id}` | Ключ админа или владельца и ID профиля | `200` и [UserResponse](#userresponse) | `400`, `401`, `403`, `404` |
| `GET /api/users/me` | Ключ активного участника или админа | `200` и поля текущего пользователя `id`, `name`, `role` | `401`, `403`, `502`, `503`, `504` |
| `PUT /api/users/{id}/password` | Авторизация владельца или админа, JSON с полем `password` | `204`, пароль обновлён | `400`, `401`, `403`, `404`, `409` |
| `GET /api/users?page=0` или `GET /api/users?afterId=42` | Ключ админа и необязательный номер страницы либо курсор | `200`, страница профилей по возрастанию ID, включая деактивированные | `400`, `401`, `403` |
| `PUT /api/users/{id}` | Ключ админа, ID профиля участника, поля `name`, `email` и текущая `version` | `200` и обновлённый [UserResponse](#userresponse) | `400`, `401`, `403`, `404`, `409` при устаревшей версии, занятом email или недопустимом состоянии профиля |
| `DELETE /api/users/{id}` | Ключ админа и ID профиля участника | `204` без тела. Повторная деактивация также возвращает `204` | `400`, `401`, `403`, `404`, `409` при деактивации админа |
| `POST /api/users/{id}/api-key/rotate` | Ключ админа и ID активного участника | `200`, профиль и новый `apiKey` | `400`, `401`, `403`, `404`, `409` при недопустимом состоянии профиля |

Сбои gRPC могут вернуть `502`, `503` или `504`. Страница списка содержит `content`, `page`, `size`, `hasNext` и `nextAfterId`. Для следующей страницы передай `nextAfterId` как `afterId`. Размер страницы задаёт `USER_PAGE_SIZE` от 1 до 100, по умолчанию 10. Для нумерованных страниц смещение ограничено `USER_MAX_PAGE_OFFSET`.

После сбоя повтори создание с исходными данными и тем же `Idempotency-Key`. Сервис вернёт исходный ключ, пока он действует. Если создание выполнялось без заголовка и ответ потерялся, найди участника и выпусти новый ключ через ротацию.

#### UserBody

| Поле | Тип | Правило |
| --- | --- | --- |
| `name` | Строка | Обязательное отображаемое имя длиной от 1 до 100 символов после удаления пробелов по краям |
| `email` | Строка | Обязательный адрес до 254 символов. Сервис удаляет пробелы по краям, приводит адрес к нижнему регистру и проверяет уникальность среди всех профилей |

```json
{
  "name": "Алексей",
  "email": "alex@example.com"
}
```

#### UserResponse

Профиль содержит `id` целого 64-битного типа, `name`, `email`, роль `PARTICIPANT` или `ADMIN`, признак активности `active` и номер версии `version`. Передай текущую `version` при обновлении профиля.

```json
{
  "id": 2,
  "name": "Алексей",
  "email": "alex@example.com",
  "role": "PARTICIPANT",
  "active": true,
  "version": 1
}
```

### Заявки на бронирование

Для заявок тоже нужен персональный ключ. Список заявок нумеруется с нуля, размер страницы задаёт `BOOKING_REQUEST_PAGE_SIZE`, по умолчанию `10`.

| Метод и путь | Доступ и результат |
| --- | --- |
| `POST /api/booking-requests` | Участник передаёт [BookingRequest](#bookingrequest) и получает `201` и заявку в статусе `PENDING`. Заявка не занимает слот |
| `GET /api/booking-requests?page=0` | Участник видит свои заявки, админ видит все |
| `GET /api/booking-requests/{id}` | Автор или админ получает карточку заявки |
| `POST /api/booking-requests/{id}/approve` | Админ получает `200`, статус `APPROVED`, `bookingId`, `approvedBy` и `approvedAt`. Повторный вызов для одобренной заявки возвращает тот же результат. Отменённая заявка, занятый слот, прошедшее время начала или неактивный автор дают `409` |
| `PUT /api/booking-requests/{id}/cancel` | Админ получает `200` и заявку со статусом `CANCELLED`. Можно передать JSON с полем `reason` до 500 символов. Связанная бронь освобождает время в расписании. |

При пересечении с действующей бронью ответ `409` содержит список `conflicts` с названием и временем каждой пересекающейся брони.

### HTTP-статусы и ошибки

| Код | Когда возвращается |
| --- | --- |
| `200 OK` | Успешное чтение или изменение помещения |
| `201 Created` | Создана бронь или помещение. Путь к ресурсу передаётся в `Location` |
| `204 No Content` | Помещение удалено или бронь отменена. Тело ответа пустое |
| `400 Bad Request` | Некорректный JSON, неизвестное поле, ошибка валидации или параметр неверного типа. Примеры — строка вместо числового `id`, пропущенный `date`, отрицательный `page`, начало брони в прошлом |
| `401 Unauthorized` | Для защищённого запроса нужен действующий ключ активного пользователя |
| `403 Forbidden` | Роль или владелец ресурса не позволяют выполнить операцию |
| `404 Not Found` | Помещение или действующая бронь не найдены. Для бронирования и расписания этот код также возможен, пока удаление помещения завершается |
| `409 Conflict` | Слот занят, заявку нельзя одобрить, email уже используется или у удаляемого помещения есть брони |
| `415 Unsupported Media Type` | Spring MVC получил запрос с телом в неподдерживаемом формате |
| `500 Internal Server Error` | Ошибка БД или транзакции в `booking-service`. Необработанные сбои приложения тоже могут дать `500` |
| `502 Bad Gateway` | Внутренняя ошибка при вызове `room-service` или `user-service` |
| `503 Service Unavailable` | `room-service` или `user-service` недоступен |
| `504 Gateway Timeout` | Для вызова к `room-service` или `user-service` истёк дедлайн |

Ошибки, обработанные приложением, возвращаются в формате `{"message":"..."}`. Например, конфликт при создании брони выглядит так.

```json
{
  "message": "Room is already booked for this time"
}
```

Проверяй прежде всего HTTP-статус. Стандартные ошибки Spring MVC, такие как `405` для неподдерживаемого метода и `415` для неверного формата тела, могут иметь другой формат JSON.

## Переменные окружения

Compose читает параметры из локального `.env`. Скопируй шаблон при первом запуске или добавь недостающие строки в существующий файл. Значения по умолчанию позволяют запустить приложения и без файла. Для защищённых операций задай `USER_ADMIN_API_KEY`. [Шаблон окружения](.env.example)

### Настройки Docker Compose

| Переменная | По умолчанию | Назначение |
| --- | --- | --- |
| `APP_PORT` | `8080` | Порт на хосте для REST, Swagger UI и OpenAPI |
| `APP_BIND_ADDRESS` | `127.0.0.1` | Адрес на хосте для REST. Для проверки с телефона можно указать LAN-IP Mac |
| `SERVER_PORT` | `8080` | HTTP-порт приложения `booking-service` и адрес для проверки его готовности |
| `APP_TIME_ZONE` | `Europe/Moscow` | Часовой пояс для локальных дат начала и окончания брони и проверки, что начало не в прошлом |
| `APP_LOG_LEVEL` | `INFO` | Уровень логирования пакета `ru.booking` во всех приложениях |
| `APP_SHUTDOWN_TIMEOUT` | `15s` | Время, отведённое на одну фазу остановки Spring |
| `ROOM_GRPC_PORT` | `9090` | Внутренний порт gRPC каталога помещений, общий для сервера, клиента и проверки готовности |
| `USER_GRPC_PORT` | `9091` | Внутренний порт gRPC каталога пользователей, общий для сервера, клиента и проверки готовности |
| `ROOM_RPC_TIMEOUT_MS` | `1000` | Дедлайн одной попытки gRPC-запроса от `booking-service` к `room-service`, в миллисекундах |
| `USER_RPC_TIMEOUT_MS` | `1000` | Дедлайн одной попытки gRPC-запроса от `booking-service` к `user-service`, в миллисекундах |
| `GRPC_RETRY_DELAY_MS` | `100` | Пауза перед повторным вызовом любого из каталогов |
| `GRPC_CLIENT_SHUTDOWN_TIMEOUT_SECONDS`, `GRPC_SERVER_SHUTDOWN_TIMEOUT_SECONDS` | `3`, `10` | Время на завершение gRPC-вызовов при остановке клиента и сервера соответственно |
| `DB_PORT` | `5432` | Порт PostgreSQL на хосте для IDE, `psql` и локально запущенных приложений. Из контейнеров PostgreSQL доступен как `db:5432` |
| `KAFKA_PORT` | `9092` | Порт Kafka на хосте. Адрес внутри Compose — `kafka:9092` |
| `POSTGRES_PASSWORD` | `postgres-local-password` | Пароль административной роли `postgres` при инициализации PostgreSQL |
| `DB_CONNECT_TIMEOUT_MS` | `2000` | Время ожидания соединения с PostgreSQL. Используется JDBC и пулом R2DBC |
| `DB_SOCKET_TIMEOUT_SECONDS` | `5` | Время ожидания чтения PostgreSQL в JDBC |
| `DB_TRANSACTION_TIMEOUT` | `5s` | Длительность транзакции по умолчанию |
| `ROOM_DB_USER` | `rooms` | Роль, которой принадлежит база `rooms` и под которой подключается `room-service` |
| `ROOM_DB_PASSWORD` | `rooms-local-password` | Пароль роли `ROOM_DB_USER` |
| `BOOKING_DB_USER` | `booking` | Роль, которой принадлежит база `booking` и под которой подключается `booking-service` |
| `BOOKING_DB_PASSWORD` | `booking-local-password` | Пароль роли `BOOKING_DB_USER` |
| `USER_DB_USER` | `users` | Роль базы `users` для `user-service` |
| `USER_DB_PASSWORD` | `users-local-password` | Пароль роли `USER_DB_USER` |
| `USER_ADMIN_NAME` | `Администратор` | Имя первого админа |
| `USER_ADMIN_EMAIL` | `admin@booking.local` | Email первого админа |
| `USER_ADMIN_API_KEY` | Пусто | Ключ для создания первого админа. Сгенерируй его командой `openssl rand -hex 32` и сохрани в локальном `.env` |
| `USER_PAGE_SIZE`, `BOOKING_REQUEST_PAGE_SIZE`, `BOOKING_HISTORY_PAGE_SIZE` | `10` для каждого списка | Размер страницы профилей, заявок и истории соответственно |

Учётные данные задаются при первом запуске на пустом томе PostgreSQL. Чтобы сменить пароль существующей роли, измени его в PostgreSQL и укажи то же значение в окружении приложений. Изменение `.env` само по себе меняет конфигурацию запуска, а роли в сохранённой базе остаются прежними.

### Настройки booking-service

| Переменная | По умолчанию | Назначение |
| --- | --- | --- |
| `BOOKING_MVC_REQUEST_TIMEOUT` | `12s` | Время ожидания асинхронного REST-запроса |
| `BOOKING_DB_QUERY_TIMEOUT_SECONDS` | `5` | Дедлайн SQL-запросов через JdbcTemplate и R2DBC |
| `BOOKING_OUTBOX_R2DBC_URL` | Пусто | Переопределение R2DBC-адреса той же базы. По умолчанию адрес берётся из JDBC |
| `BOOKING_OUTBOX_MAX_CONNECTIONS`, `BOOKING_OUTBOX_BATCH_SIZE` | `2`, `32` | Размер пула R2DBC и максимальное число событий в порции |
| `BOOKING_OUTBOX_POLL_INTERVAL_MS`, `BOOKING_ROOM_DELETION_POLL_INTERVAL_MS`, `BOOKING_WORKER_RETRY_DELAY_MS` | `250`, `2000`, `2000` | Интервалы проверки outbox и незавершённых удалений, а также пауза после ошибки фоновой задачи |
| `BOOKING_WORKER_SHUTDOWN_TIMEOUT_MS`, `BOOKING_WORKER_CANCEL_TIMEOUT_MS` | `10000`, `2000` | Время на завершение фоновых задач и дополнительное ожидание после их отмены |
| `BOOKING_KAFKA_EVENTS_TOPIC`, `BOOKING_KAFKA_HISTORY_GROUP` | `booking-events-v1`, `booking-history-v1` | Топик событий брони и группа обработчика истории |
| `BOOKING_KAFKA_TOPIC_PARTITIONS`, `BOOKING_KAFKA_TOPIC_REPLICAS` | `1`, `1` | Число партиций и реплик при настройке топиков. Локальный Compose запускает один брокер |
| `BOOKING_KAFKA_CONSUMER_RETRY_DELAY_MS` | `1000` | Пауза между попытками обработки сообщения |
| `BOOKING_KAFKA_PRODUCER_MAX_BLOCK_MS`, `BOOKING_KAFKA_PRODUCER_REQUEST_TIMEOUT_MS`, `BOOKING_KAFKA_PRODUCER_DELIVERY_TIMEOUT_MS` | `2000`, `2500`, `5000` | Время блокировки отправителя, ожидания ответа брокера и доставки сообщения |
| `BOOKING_KAFKA_ADMIN_OPERATION_TIMEOUT`, `BOOKING_KAFKA_ADMIN_REQUEST_TIMEOUT_MS`, `BOOKING_KAFKA_ADMIN_API_TIMEOUT_MS` | `4s`, `2000`, `5000` | Дедлайны настройки топиков, отдельного запроса к брокеру и административного вызова Kafka |

### Настройки user-service

| Переменная | По умолчанию | Назначение |
| --- | --- | --- |
| `USER_SECURITY_DIR` | `./.local/user-security` | Каталог сертификатов и pepper для Compose. Реплики с общей базой используют один pepper |
| `USER_TLS_BOOKING_IDENTITY`, `USER_TLS_HEALTH_IDENTITY` | `booking-service`, `user-health` | Разные DNS SAN клиентских сертификатов для каталога и readiness |
| `USER_ADMIN_ROTATE_KEY` | `false` | Явная смена ключа действующего администратора при запуске |
| `USER_MAX_PAGE_OFFSET` | `10000` | Максимальное смещение для нумерованных страниц |
| `USER_DB_CONNECT_TIMEOUT_MS`, `USER_DB_BUDGET_MS` | `750`, `800` | Ожидание соединения и бюджет SQL-транзакции |
| `USER_DB_MAX_POOL_SIZE`, `USER_DB_MIN_IDLE`, `USER_DB_MAX_LIFETIME_MS`, `USER_DB_CANCEL_SIGNAL_TIMEOUT_SECONDS` | `8`, `1`, `1800000`, `1` | Размер и срок жизни соединений Hikari и дедлайн PostgreSQL cancel |
| `USER_DB_THREADS`, `USER_RPC_THREADS`, `USER_RPC_QUEUE_SIZE`, `USER_MAX_CONCURRENT_CALLS` | `7`, `4`, `128`, `32` | Конкурентность JDBC, исполнителя gRPC и лимит вызовов на соединение |
| `USER_GRPC_MAX_MESSAGE_BYTES`, `USER_GRPC_MAX_METADATA_BYTES` | `8192`, `8192` | Ограничения входящего сообщения и метаданных |
| `USER_GRPC_KEEPALIVE_SECONDS`, `USER_GRPC_KEEPALIVE_TIMEOUT_SECONDS` | `60`, `10` | Интервал и дедлайн HTTP/2 keepalive |
| `USER_GRPC_MAX_IDLE_SECONDS`, `USER_GRPC_MAX_AGE_SECONDS`, `USER_GRPC_MAX_AGE_GRACE_SECONDS` | `300`, `3600`, `30` | Лимиты простоя, возраста соединения и завершения активных вызовов |
| `USER_HEALTH_INTERVAL_MS`, `USER_HEALTH_PROBE_TIMEOUT_MS` | `1000`, `2000` | Интервал проверки БД и дедлайн клиентского gRPC healthcheck |
| `USER_INVALID_KEY_ALERT_THRESHOLD`, `USER_INVALID_KEY_ALERT_INTERVAL_MS` | `10`, `60000` | Порог предупреждения об ошибках ключей и минимальный интервал между предупреждениями |
| `USER_LOG_FORMAT`, `USER_OTLP_TRACES_ENDPOINT` | `logstash`, пусто | Формат JSON-логов и необязательный адрес OTLP/gRPC-коллектора |

`make user-security` создаёт материалы для локального запуска. Для развёртывания подготовь серверный сертификат с DNS-именем `USER_SERVICE_HOST`, отдельный клиентский сертификат для `booking-service`, сертификат для healthcheck и файл `pepper` с 32 случайными байтами. Сохраняй pepper вместе с резервной копией конфигурации. От него зависит проверка действующих ключей и восстановление ответов по ключу идемпотентности.

Логи gRPC содержат `request_id` и `trace_id`. Для отправки OpenTelemetry-трасс укажи OTLP-коллектор в `USER_OTLP_TRACES_ENDPOINT`.

### Готовность и остановка в Compose

| Переменная | По умолчанию | Назначение |
| --- | --- | --- |
| `HEALTHCHECK_RETRIES` | `20` | Число неудачных проверок до статуса `unhealthy` |
| `DB_HEALTHCHECK_INTERVAL`, `DB_HEALTHCHECK_TIMEOUT` | `3s`, `3s` | Интервал и дедлайн проверки PostgreSQL |
| `KAFKA_HEALTHCHECK_INTERVAL`, `KAFKA_HEALTHCHECK_TIMEOUT`, `KAFKA_HEALTHCHECK_START_PERIOD` | `5s`, `5s`, `10s` | Интервал, дедлайн и время на начальный запуск Kafka |
| `CATALOG_HEALTHCHECK_INTERVAL`, `CATALOG_HEALTHCHECK_TIMEOUT`, `CATALOG_HEALTHCHECK_CONNECT_TIMEOUT_SECONDS` | `3s`, `3s`, `2` | Интервал и дедлайн проверок каталогов. Тайм-аут TCP применяется к `room-service` |
| `BOOKING_HEALTHCHECK_INTERVAL`, `BOOKING_HEALTHCHECK_TIMEOUT` | `5s`, `4s` | Интервал и дедлайн проверки REST API |
| `CATALOG_STOP_GRACE_PERIOD`, `BOOKING_STOP_GRACE_PERIOD` | `20s`, `60s` | Время на остановку контейнеров каталогов и `booking-service` |

### Адреса в Compose и вне Compose

| Переменная | Значение вне Compose по умолчанию | Где используется |
| --- | --- | --- |
| `ROOM_DB_URL` | `jdbc:postgresql://localhost:5432/rooms` | JDBC-адрес для `room-service`. Compose передаёт `jdbc:postgresql://db:5432/rooms` |
| `BOOKING_DB_URL` | `jdbc:postgresql://localhost:5432/booking` | JDBC-адрес для `booking-service`. Compose передаёт `jdbc:postgresql://db:5432/booking` |
| `USER_DB_URL` | `jdbc:postgresql://localhost:5432/users` | JDBC-адрес для `user-service`. Compose передаёт `jdbc:postgresql://db:5432/users` |
| `ROOM_SERVICE_HOST` | `localhost` | Хост каталога для gRPC-клиента в `booking-service`. Compose передаёт `room-service` |
| `USER_SERVICE_HOST` | `localhost` | Хост `user-service` для gRPC-клиента. Compose передаёт `user-service` |
| `KAFKA_BOOTSTRAP_SERVERS` | `localhost:9092` | Начальный адрес брокера для `booking-service`. Compose передаёт `kafka:9092` |
| `USER_TLS_CA_FILE`, `USER_TLS_CERT_FILE`, `USER_TLS_KEY_FILE` | `ca.pem`, `server.pem`, `server-key.pem` в `.local/user-security` | CA и удостоверение gRPC-сервера |
| `USER_CLIENT_TLS_CERT_FILE`, `USER_CLIENT_TLS_KEY_FILE` | `booking.pem`, `booking-key.pem` в том же каталоге | Удостоверение клиента в `booking-service` |
| `USER_HEALTH_TLS_CERT_FILE`, `USER_HEALTH_TLS_KEY_FILE`, `USER_HEALTH_HOST` | `health.pem`, `health-key.pem`, `localhost` | Удостоверение и адрес клиентской проверки готовности |
| `USER_KEY_PEPPER_FILE` | `.local/user-security/pepper` | 32-байтовый секрет для HMAC |

При запуске из IDE или JAR передай значения из `.env` в окружение приложения. Локальные JDBC-адреса используют `DB_PORT`, адрес Kafka использует `KAFKA_PORT`. Если поменял `USER_SECURITY_DIR`, укажи пути к сгенерированным файлам через переменные TLS и `USER_KEY_PEPPER_FILE` из таблицы.

Адрес R2DBC по умолчанию строится из `BOOKING_DB_URL`. Обработчик берёт учётные данные из настроек подключения `booking-service`, если они отсутствуют в адресе R2DBC.

## Схема PostgreSQL

В одном экземпляре PostgreSQL находятся базы `rooms`, `users` и `booking`. Таблицы находятся в схеме `public`. `booking-service` проверяет существование помещения и пользователя по gRPC. Транзакционная блокировка в базе `booking` координирует удаление помещения, прямое бронирование и одобрение заявок.

### База `rooms`

#### `rooms`

Каталог помещений. Миграция [V1__create_rooms.sql](room-service/src/main/resources/db/room/V1__create_rooms.sql).

| Колонка | Тип и ограничения | Назначение |
| --- | --- | --- |
| `id` | `BIGINT`, первичный ключ, identity | ID помещения, генерируется PostgreSQL |
| `name` | `VARCHAR(100) NOT NULL`, проверка непустого значения после `trim` | Название помещения |
| `capacity` | `INTEGER NOT NULL`, больше `0` | Вместимость помещения |
| `description` | `VARCHAR(1000) NOT NULL DEFAULT ''` | Описание помещения |

### База `users`

#### `users`

Справочник пользователей и данные для проверки ключей. Миграция V2 преобразует старые SHA-256-хеши в двоичный формат, а первый успешный запрос со старым ключом переводит его на HMAC-SHA256. Для записей из V1 начальные времена аудита отражают момент миграции. При деактивации профиль и его email сохраняются. [Схема профилей](user-service/src/main/resources/db/user/V1__create_users.sql), [миграция V2](user-service/src/main/resources/db/user/V2__harden_user_profiles.sql)

| Колонка | Тип и ограничения | Назначение |
| --- | --- | --- |
| `id` | `BIGINT`, первичный ключ, identity | ID профиля, генерируется PostgreSQL |
| `name` | `VARCHAR(100) NOT NULL` | Отображаемое имя |
| `email` | `VARCHAR(254) NOT NULL UNIQUE` | Нормализованный email |
| `role` | `VARCHAR(11) NOT NULL`, `PARTICIPANT` или `ADMIN` | Роль профиля |
| `active` | `BOOLEAN NOT NULL DEFAULT TRUE` | Признак активности профиля |
| `api_key_hash` | `BYTEA NOT NULL UNIQUE`, 32 байта | HMAC-SHA256 для новых ключей, SHA-256 для записей до первого успешного запроса |
| `key_scheme` | `SMALLINT NOT NULL`, `1` или `2` | Схема проверки персонального ключа |
| `created_at`, `updated_at` | `TIMESTAMPTZ NOT NULL` | Время создания и последнего изменения |
| `version` | Положительный `BIGINT` | Версия профиля для конкурентных обновлений |
| `creation_id`, `creation_fingerprint` | Уникальный `UUID` и 32 байта HMAC, оба могут быть `NULL` | Данные для безопасного повтора создания профиля |

### База `booking`

Начальная схема и изменения для согласования брони описаны в миграциях [V1__create_booking_tables.sql](booking-service/src/main/resources/db/booking/V1__create_booking_tables.sql) и [V2__add_booking_owners_and_requests.sql](booking-service/src/main/resources/db/booking/V2__add_booking_owners_and_requests.sql).

#### `bookings`

Текущие записи бронирования, из которых читаются расписание и карточка брони. При отмене строка удаляется.

| Колонка | Тип и ограничения | Назначение |
| --- | --- | --- |
| `id` | `BIGINT`, первичный ключ, identity | ID брони, генерируется PostgreSQL |
| `room_id` | `BIGINT NOT NULL`, больше `0` | ID помещения из базы `rooms` |
| `user_id` | `BIGINT`, больше `0` или `NULL` | ID владельца. Старые брони сохраняют `NULL` |
| `booked_by` | `VARCHAR(100) NOT NULL`, проверка непустого значения после `trim` | Имя бронирующего |
| `title` | `VARCHAR(200) NOT NULL`, проверка непустого значения после `trim` | Название встречи |
| `start_time` | `TIMESTAMP(6) WITHOUT TIME ZONE NOT NULL` | Локальное время начала с точностью до микросекунд |
| `end_time` | `TIMESTAMP(6) WITHOUT TIME ZONE NOT NULL`, позже `start_time` | Локальное время окончания с точностью до микросекунд |

Индекс `idx_bookings_room_time` по `room_id`, `start_time` и `end_time` используется для поиска по помещению и интервалу.

#### `booking_requests`

Заявка хранит ID автора и помещения, название, интервал и статус. После одобрения сохраняются ID брони, ID админа и время одобрения. При отмене связанной брони заявка получает статус `CANCELLED` и сохраняет сведения об одобрении. При отмене из списка заявок администратор может добавить причину.

#### `room_deletions`

Отметки об удалении помещений. Запись сразу запрещает создание новой брони для помещения и сохраняется после завершения удаления.

| Колонка | Тип и ограничения | Назначение |
| --- | --- | --- |
| `room_id` | `BIGINT`, первичный ключ | ID помещения, для которого начато удаление |
| `completed` | `BOOLEAN NOT NULL DEFAULT FALSE` | `false` — удаление ожидает завершения. `true` — удаление подтверждено сервисом помещений |

#### `booking_outbox`

Исходящие события, которые ещё должны быть подтверждены Kafka.

| Колонка | Тип и ограничения | Назначение |
| --- | --- | --- |
| `id` | `BIGINT`, первичный ключ, identity | ID записи outbox, используется для выбора следующей записи на отправку |
| `booking_id` | `BIGINT NOT NULL` | ID брони, который используется как ключ Kafka-сообщения |
| `payload` | `TEXT NOT NULL` | JSON события с объектом `booking`, полем `status` и моментом `changedAt` |

#### `booking_history`

Таблица для чтения истории. Kafka-обработчик хранит здесь последнее состояние каждой брони, включая отменённые.

| Колонка | Тип и ограничения | Назначение |
| --- | --- | --- |
| `booking_id` | `BIGINT`, первичный ключ | Исходный ID брони. Одна запись истории на ID |
| `room_id` | `BIGINT NOT NULL` | ID помещения, для которого создавалась бронь |
| `user_id` | `BIGINT`, больше `0` или `NULL` | ID владельца из события |
| `booked_by` | `VARCHAR(100) NOT NULL` | Имя бронирующего на момент записи события |
| `title` | `VARCHAR(200) NOT NULL` | Название встречи из события |
| `start_time` | `TIMESTAMP(6) WITHOUT TIME ZONE NOT NULL` | Локальное время начала брони |
| `end_time` | `TIMESTAMP(6) WITHOUT TIME ZONE NOT NULL` | Локальное время окончания брони |
| `status` | `VARCHAR(9) NOT NULL`, `CONFIRMED` или `CANCELLED` | Последний обработанный статус брони |
| `changed_at` | `TIMESTAMP WITH TIME ZONE NOT NULL` | Момент изменения статуса. В REST выдаётся в UTC |

### Служебная таблица `flyway_schema_history`

Flyway создаёт эту таблицу отдельно в каждой базе для учёта применённых миграций.

| Колонка | Тип | Назначение |
| --- | --- | --- |
| `installed_rank` | `INTEGER`, первичный ключ | Порядок применения миграции |
| `version` | `VARCHAR(50)`, допускает `NULL` | Версия миграции, например `1` |
| `description` | `VARCHAR(200)` | Краткое описание миграции |
| `type` | `VARCHAR(20)` | Тип миграции, например `SQL` |
| `script` | `VARCHAR(1000)` | Имя скрипта миграции |
| `checksum` | `INTEGER`, допускает `NULL` | Контрольная сумма для проверки содержимого скрипта |
| `installed_by` | `VARCHAR(100)` | Роль PostgreSQL, применившая миграцию |
| `installed_on` | `TIMESTAMP WITHOUT TIME ZONE` | Дата и время применения |
| `execution_time` | `INTEGER` | Длительность выполнения в миллисекундах |
| `success` | `BOOLEAN` | Успешно ли выполнилась миграция |

## Команды и тесты

| Команда | Действие |
| --- | --- |
| `make run` или `make up` | Собрать образы и дождаться готовности всех контейнеров |
| `make status` | Проверить состояние контейнеров |
| `make logs` | Смотреть логи трёх приложений |
| `make down` | Остановить backend с сохранением данных |
| `make db` | Запустить PostgreSQL и подготовить базу `users` |
| `make infra` | Запустить PostgreSQL и Kafka для разработки |
| `make user-security` | Подготовить локальные сертификаты mTLS и секрет HMAC |
| `make build` | Собрать исполняемые JAR всех сервисов |
| `make test` | Запустить модульные и MVC-тесты |
| `make test-integration` | Запустить интеграционные тесты `user-service` и сквозные тесты всех трёх сервисов |
| `make check` | Выполнить KtLint и все тесты |
| `make format` | Применить форматирование KtLint |
| `make clean` | Удалить результаты сборки Gradle |

### Запуск из IDE или JAR

Нужны JDK 21, Docker Compose и OpenSSL. Если `.env` ещё нет, скопируй `.env.example` в `.env` и задай `USER_ADMIN_API_KEY` для первого админа, как описано в разделе [«Запуск»](#запуск).

Из корня проекта подними PostgreSQL и Kafka, подготовь базу `users` и файлы mTLS.

```bash
make infra user-security
```

Для запуска JAR собери приложения командой `make build`. В каждом из трёх терминалов перейди в корень проекта и загрузи переменные из `.env`.

```bash
set -a
. ./.env
set +a
```

Запусти по одному сервису в каждом терминале. Сначала запусти `room-service` и `user-service`, затем `booking-service`.

```bash
java -jar room-service/build/libs/app.jar
java -jar user-service/build/libs/app.jar
java -jar booking-service/build/libs/app.jar
```

При запуске из IDE передай те же переменные в конфигурации трёх приложений и укажи корень репозитория как рабочую директорию. Адреса и пути к сертификатам описаны в разделе [«Адреса в Compose и вне Compose»](#адреса-в-compose-и-вне-compose).

### Интеграционные тесты

Для `make test-integration` нужны JDK 21, запущенный Docker и OpenSSL. Testcontainers поднимает тестовые PostgreSQL и Kafka, а тесты запускают сервисы самостоятельно.

Сквозные тесты проверяют подачу и одобрение заявки, обновление истории по событиям Kafka, Swagger, пагинацию, пересечения интервалов, конкурентные запросы и обработку сбоев зависимостей. Интеграционные тесты `user-service` проверяют миграции, создание первого админа, ротацию ключей, готовность по mTLS и дедлайны gRPC.
