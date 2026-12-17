# Cloud Storage TRKPO

Основа курсового проекта облачного хранилища на Java 21 и Spring Boot 3.5.

## Локальный запуск

Требуются JDK 21+, Maven 3.9+ и PostgreSQL 16+. Redis и MinIO нужны для работы
соответствующих адаптеров; ffmpeg должен быть доступен в `PATH` для конвертации
медиа. По умолчанию приложение
подключается к `jdbc:postgresql://localhost:5432/cloud_storage` с реквизитами
`cloud_storage/cloud_storage`; их можно переопределить переменными
`SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME` и
`SPRING_DATASOURCE_PASSWORD`.
Требуется Docker Engine с Docker Compose v2:

Адрес Redis задаётся через `SPRING_DATA_REDIS_URL` (по умолчанию
`redis://localhost:6379`). Настройки MinIO: `MINIO_ENDPOINT`,
`MINIO_ACCESS_KEY`, `MINIO_SECRET_KEY`, `MINIO_BUCKET`. Параметры ffmpeg:
`FFMPEG_EXECUTABLE` и `FFMPEG_TIMEOUT`. Значения MinIO по умолчанию предназначены
только для локальной разработки.

```bash
cp .env.example .env
docker compose up --build -d
```

Миграции схемы выполняются Flyway при запуске. Hibernate проверяет соответствие
JPA-сущностей схеме, но не изменяет её.

Проверка состояния приложения доступна по адресу `http://localhost:8080/actuator/health`.
Тесты запускаются командой:
Compose запускает Spring Boot API, PostgreSQL, Redis, MinIO и Nginx. При первом
запуске для MinIO автоматически создаётся бакет из `S3_BUCKET`. Переменные в
`.env` переопределяют локальные значения по умолчанию; пароли из примера
предназначены только для разработки на своей машине.

| Сервис | Адрес | Учётные данные по умолчанию |
| --- | --- | --- |
| API | http://localhost:8080 | — |
| Nginx reverse proxy | http://localhost | — |
| PostgreSQL | localhost:5432 | `cloud_storage` / `cloud_storage_dev` |
| Redis | localhost:6379 | — |
| S3 API (MinIO) | http://localhost:9000 | `cloud_storage` / `cloud_storage_dev` |
| MinIO Console | http://localhost:9001 | `cloud_storage` / `cloud_storage_dev` |

Проверка API: `http://localhost:8080/actuator/health` или
`http://localhost/actuator/health`. Остановить сервисы без удаления данных:

```bash
docker compose down
```

Для интеграционных тестов требуется Docker Engine 25+.
Для ручного запуска приложения на хосте установите JDK 21+ и Maven 3.9+,
запустите PostgreSQL, Redis и MinIO через Compose и задайте соответствующие
`SPRING_DATASOURCE_*`, `SPRING_DATA_REDIS_URL` и `MINIO_*` переменные окружения.
Для локальной подписи JWT задайте `JWT_SECRET` как Base64-строку из не менее
32 случайных байт (например, `openssl rand -base64 32`).

## Git flow, PR и Definition of Done

- Работа ведётся в feature-ветках; изменения передаются через pull request, а
  не напрямую в базовые ветки. Зависимые PR направляются в предыдущую feature-ветку
  и вливаются по порядку после ревью.
- Каждый PR должен ссылаться на GitHub issue. В описании указываются связанные
  требования `F_*` и/или раздел HLD; для инфраструктурных изменений без `F_*`
  указывается соответствующий раздел HLD.
- PR готов к завершению, когда приложение собирается и запускается, необходимые
  проверки проходят, документация и миграции обновлены, а изменения одобрены
  другим участником команды. Не вливайте PR без одобрения.
- Тестовые исходники хранятся отдельно в ветке `tests/cloud-storage-suite`;
  они запускаются для проверки, но не включаются в feature PR.
- Приложение и локальные зависимости должны подниматься командой
  `docker compose up --build -d`; секреты и личные настройки задаются через
  неотслеживаемый `.env`, а не коммитятся в репозиторий.

## Структура

- `ru.trkpo.cloudstorage` — основной пакет приложения.
- `src/main/resources/application.properties` — конфигурация приложения и Actuator.
- `src/main/resources/db/migration` — версионируемые миграции PostgreSQL.
- `ru.trkpo.cloudstorage.persistence.entity` — JPA-сущности.
- `ru.trkpo.cloudstorage.application.port` — порты внешних зависимостей.
- `ru.trkpo.cloudstorage.infrastructure` — адаптеры MinIO, Redis, ffmpeg и системных провайдеров.
- `ru.trkpo.cloudstorage.application.audit` — синхронная запись операций и отказов.
- `ru.trkpo.cloudstorage.application.scheduler` — каркас фоновых задач на `ClockPort`.

`OperationLogService` записывает успешную операцию в текущей транзакции, а отказ — в отдельной, чтобы запись сохранялась при откате исходной операции. Для планировщика задайте `SCHEDULER_FIXED_DELAY` (по умолчанию `PT1M`); каждая задача `ScheduledTask` получает единый снимок времени от `ClockPort`.

Регистрация доступна через `POST /app/v1/auth/register`. Поле `displayName` необязательно; если его нет, используется часть email до `@`. Пароли хранятся в виде BCrypt-хеша.
- `src/main/resources/application.properties` — базовая конфигурация приложения и Actuator.
- `compose.yaml` — локальные API, PostgreSQL, Redis, MinIO и Nginx.
- `docker/nginx/default.conf` — локальный reverse proxy на API.

Тесты запускаются командой:

```bash
mvn test
```
