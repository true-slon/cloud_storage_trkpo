# Cloud Storage TRKPO

Основа курсового проекта облачного хранилища на Java 21 и Spring Boot 3.5.

## Запуск

Требуются JDK 21+, Maven 3.9+ и PostgreSQL 16+. По умолчанию приложение
подключается к `jdbc:postgresql://localhost:5432/cloud_storage` с реквизитами
`cloud_storage/cloud_storage`; их можно переопределить переменными
`SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME` и
`SPRING_DATASOURCE_PASSWORD`.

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
