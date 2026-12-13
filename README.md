# Cloud Storage TRKPO

Основа курсового проекта облачного хранилища на Java 21 и Spring Boot 3.5.

## Запуск

Требуются JDK 21+ и Maven 3.9+:

```bash
mvn spring-boot:run
```

Проверка состояния приложения доступна по адресу `http://localhost:8080/actuator/health`.
Тесты запускаются командой:

```bash
mvn test
```

## Структура

- `ru.trkpo.cloudstorage` — основной пакет приложения.
- `src/main/resources/application.properties` — конфигурация приложения и Actuator.
