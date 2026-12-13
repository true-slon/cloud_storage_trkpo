# Cloud Storage TRKPO

Основа курсового проекта облачного хранилища на Java 21 и Spring Boot 3.5.

## Локальный запуск

Требуется Docker Engine с Docker Compose v2:

```bash
cp .env.example .env
docker compose up --build -d
```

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
- `src/main/resources/application.properties` — базовая конфигурация приложения и Actuator.
- `compose.yaml` — локальные API, PostgreSQL, Redis, MinIO и Nginx.
- `docker/nginx/default.conf` — локальный reverse proxy на API.

Тесты запускаются командой:

```bash
mvn test
```
