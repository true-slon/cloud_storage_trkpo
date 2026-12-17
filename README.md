# Cloud Storage TRKPO

Основа курсового проекта облачного хранилища на Java 21 и Spring Boot 3.5.

## Запуск

### Полный локальный запуск с UI

Требуются JDK 21+, Maven 3.9+ и Docker Engine с Docker Compose. Сначала соберите
backend JAR на хосте, затем скопируйте пример переменных, при необходимости
поменяйте порты и запустите стек:

```bash
mvn -DskipTests clean package
cp .env.example .env
docker compose up --build
```

На Windows вместо `cp` можно выполнить `Copy-Item .env.example .env` в PowerShell.
JAR собирается на хосте, чтобы Maven использовал локальные настройки сертификатов
и доступ к репозиториям зависимостей.
После запуска откройте UI по адресу `http://localhost:5173`. Backend доступен
на `http://localhost:8080`, MinIO Console — на `http://localhost:9001`.
PostgreSQL, Redis и MinIO запускаются вместе с API; схема создаётся Flyway.
Остановка без удаления локальных данных: `docker compose down`. Для полного
сброса данных используйте `docker compose down -v`.

Для разработки UI без контейнера запустите backend и зависимости через Compose,
а затем в другом терминале выполните `cd frontend && npm ci && npm run dev`.
Vite проксирует API-запросы на `localhost:8080`.

### Запуск только backend

Требуются JDK 21+, Maven 3.9+ и PostgreSQL 16+. Redis и MinIO нужны для работы
соответствующих адаптеров; ffmpeg должен быть доступен в `PATH` для конвертации
медиа. По умолчанию приложение
подключается к `jdbc:postgresql://localhost:5432/cloud_storage` с реквизитами
`cloud_storage/cloud_storage`; их можно переопределить переменными
`SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME` и
`SPRING_DATASOURCE_PASSWORD`.

Адрес Redis задаётся через `SPRING_DATA_REDIS_URL` (по умолчанию
`redis://localhost:6379`). Настройки MinIO: `MINIO_ENDPOINT`,
`MINIO_ACCESS_KEY`, `MINIO_SECRET_KEY`, `MINIO_BUCKET`. Параметры ffmpeg:
`FFMPEG_EXECUTABLE` и `FFMPEG_TIMEOUT`. Значения MinIO по умолчанию предназначены
только для локальной разработки.

```bash
mvn spring-boot:run
```

Миграции схемы выполняются Flyway при запуске. Hibernate проверяет соответствие
JPA-сущностей схеме, но не изменяет её.

Проверка состояния приложения доступна по адресу `http://localhost:8080/actuator/health`.
Тесты запускаются командой:

```bash
mvn test
```

Для интеграционных тестов требуется Docker Engine 25+.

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

Вход, обновление сессии, выход и профиль доступны через `/app/v1/auth/login`,
`/app/v1/auth/refresh`, `/app/v1/auth/logout` и `/app/v1/auth/me`. Задайте
`JWT_SECRET` в Base64 (не менее 32 случайных байт) для стабильной подписи access-токенов;
без него ключ создаётся заново при старте приложения, поэтому ранее выданные access-токены
станут недействительными.

Access-токен действует 1 час; хеш refresh-токена хранится в PostgreSQL, а сессия
продлевается при обновлении токена и истекает после 30 суток бездействия. Выход
отзывает refresh-токен и блокирует access-токены этой сессии в Redis до истечения
их срока действия.

Квота текущего пользователя доступна через `GET /api/user/storage`. Сервис квоты
атомарно меняет занятое место в пределах лимита 10 ГБ и сбрасывает кэш индикатора
после фиксации транзакции. Перед началом загрузки набора файлов клиент может
проверить его суммарный размер запросом `POST /api/user/storage/check` с JSON
`{"totalSizeBytes":12345}`; при нехватке места API отвечает `507` с кодом
`STORAGE_QUOTA_EXCEEDED`. Сама загрузка повторно проверяет квоту атомарно.

Содержимое каталога доступно через `GET /api/folders?parentId=<uuid>`; без
`parentId` возвращается корень. `POST /api/folders` принимает `folderName` и
необязательный `parentFolderId`. Имена папок ограничены 255 символами и могут
содержать буквы, цифры, пробелы, дефисы и подчёркивания. В пределах одного
каталога имя папки не может совпадать без учёта регистра с именем другой папки
или файла. Успешное создание сбрасывает кэш листинга родительского каталога.

Файл загружается запросом `multipart/form-data` на `POST /api/files`; поле файла
называется `file`, а `parentFolderId` необязателен и указывает папку назначения
(без него файл попадёт в корень). Максимальный размер файла — 4 ГБ. Успешный
ответ содержит запись файла для обновления листинга каталога.

Тип файла определяется по содержимому. Для изображений и видео после фиксации
загрузки асинхронно создаются превью WebP и WebM; видеопревью ограничено размером
1280×720 и целевым/максимальным битрейтом 3500 кбит/с. Поле `previewStatus`
показывает `PENDING`, `READY`, `FAILED` или `UNSUPPORTED`. Защищённый endpoint
`GET /api/files/{fileId}/preview` отдаёт изображение в WebP, PDF и TXT inline;
для изображения он отвечает `409 PREVIEW_NOT_READY`, пока генерация не завершена.
Для видео endpoint отдаёт сгенерированное WebM-превью, для аудио — исходный файл
с его MIME-типом. Поддерживаются byte-range запросы (`Accept-Ranges: bytes`,
ответ `206 Partial Content`), необходимые встроенным видео- и аудиоплеерам для
перемотки.

Несколько файлов можно передать повторяющимися multipart-полями `files` на
`POST /api/files/batch`. Перед загрузкой API проверяет суммарный размер набора
против свободной квоты; при ошибке вся batch-транзакция откатывается.

Базовый UI поддерживает регистрацию и вход, просмотр папок и файлов, создание
папок, индикатор квоты и загрузку одного или нескольких файлов с проверкой
суммарной квоты. Сессия сохраняется в браузере через refresh-токен.
