package ru.trkpo.cloudstorage;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import ru.trkpo.cloudstorage.application.audit.OperationContext;
import ru.trkpo.cloudstorage.application.audit.OperationLogService;
import ru.trkpo.cloudstorage.application.port.CachePort;
import ru.trkpo.cloudstorage.application.quota.QuotaService;
import ru.trkpo.cloudstorage.application.quota.StorageQuotaExceededException;
import ru.trkpo.cloudstorage.application.filesystem.FolderService;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class CloudStorageApplicationTests {

    @Container
    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine");

    @Container
    private static final GenericContainer<?> REDIS =
            new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
                    .withExposedPorts(6379);

    @LocalServerPort
    private int port;

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private OperationLogService operationLogService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private QuotaService quotaService;

    @Autowired
    private CachePort cachePort;

    @DynamicPropertySource
    static void configureDataSource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.data.redis.url", () -> "redis://"
                + REDIS.getHost() + ":" + REDIS.getFirstMappedPort());
    }

    @Test
    void healthEndpointReportsUp() {
        var response = restTemplate.getForEntity(
                "http://localhost:" + port + "/actuator/health",
                String.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).contains("\"status\":\"UP\"");
    }

    @Test
    void flywayCreatesAllCloudStorageTables() {
        var tables = jdbcTemplate.queryForList("""
                SELECT table_name
                FROM information_schema.tables
                WHERE table_schema = 'public'
                  AND table_type = 'BASE TABLE'
                """, String.class);

        assertThat(tables).contains(
                "dat_users",
                "user_sessions",
                "folders",
                "files",
                "link_files_folders",
                "shared_links",
                "trash_bin",
                "operation_log"
        );
    }

    @Test
    void operationLogPersistsSuccessfulOperationDetails() {
        var context = new OperationContext(
                null,
                "FILE_UPLOAD",
                "FILE",
                UUID.randomUUID(),
                "127.0.0.1"
        );

        operationLogService.recordSuccess(context);

        var row = jdbcTemplate.queryForMap("""
                SELECT operation_type, entity_type, entity_id, result_status, ip_address,
                       error_message, created_at
                FROM operation_log
                WHERE entity_id = ?
                """, context.entityId());
        assertThat(row.get("operation_type")).isEqualTo("FILE_UPLOAD");
        assertThat(row.get("entity_type")).isEqualTo("FILE");
        assertThat(row.get("result_status")).isEqualTo("SUCCESS");
        assertThat(row.get("ip_address")).isEqualTo("127.0.0.1");
        assertThat(row.get("error_message")).isNull();
        assertThat(row.get("created_at")).isNotNull();
    }

    @Test
    void failureLogSurvivesRollbackOfTheOperation() {
        var context = new OperationContext(
                null,
                "FILE_UPLOAD",
                "FILE",
                UUID.randomUUID(),
                null
        );
        var transactionTemplate = new TransactionTemplate(transactionManager);

        assertThatThrownBy(() -> transactionTemplate.execute(status -> {
            operationLogService.recordFailure(context, "storage unavailable");
            throw new IllegalStateException("roll back operation");
        })).isInstanceOf(IllegalStateException.class);

        var row = jdbcTemplate.queryForMap("""
                SELECT result_status, error_message
                FROM operation_log
                WHERE entity_id = ?
                """, context.entityId());
        assertThat(row.get("result_status")).isEqualTo("FAILURE");
        assertThat(row.get("error_message")).isEqualTo("storage unavailable");
    }

    @Test
    void successLogRollsBackWithTheOperation() {
        var context = new OperationContext(
                null,
                "FILE_UPLOAD",
                "FILE",
                UUID.randomUUID(),
                null
        );
        var transactionTemplate = new TransactionTemplate(transactionManager);

        transactionTemplate.executeWithoutResult(status -> {
            operationLogService.recordSuccess(context);
            status.setRollbackOnly();
        });

        var count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM operation_log WHERE entity_id = ?",
                Long.class,
                context.entityId()
        );
        assertThat(count).isZero();
    }

    @Test
    void registrationCreatesAccountWithHashedPasswordAndDefaultDisplayName() {
        var email = uniqueEmail();
        var response = register(email, "secure-pass-1");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getBody()).isNotNull();
        var body = response.getBody();
        var userId = UUID.fromString((String) body.get("id"));
        assertThat(body.get("email")).isEqualTo(email);
        assertThat(body.get("displayName")).isEqualTo(email.substring(0, email.indexOf('@')));
        assertThat(body.get("storageLimitBytes")).isEqualTo(10_737_418_240L);

        var userRow = jdbcTemplate.queryForMap(
                "SELECT password_hash FROM dat_users WHERE id = ?",
                userId
        );
        var passwordHash = (String) userRow.get("password_hash");
        assertThat(passwordHash).isNotEqualTo("secure-pass-1");
        assertThat(passwordEncoder.matches("secure-pass-1", passwordHash)).isTrue();

        var auditStatus = jdbcTemplate.queryForObject("""
                SELECT result_status FROM operation_log
                WHERE operation_type = 'USER_REGISTER' AND entity_id = ?
                """, String.class, userId);
        assertThat(auditStatus).isEqualTo("SUCCESS");
    }

    @Test
    void registrationRejectsInvalidEmailWithProblemResponseAndAuditEntry() {
        var email = "not-an-email-" + UUID.randomUUID();
        var response = register(email, "secure-pass-1");

        assertProblem(
                response,
                "INVALID_EMAIL",
                "Некорректный email"
        );
        assertThat(userCount(email)).isZero();
        assertFailureAudit("Некорректный email");
    }

    @Test
    void registrationRejectsPasswordsShorterThanEightCharacters() {
        var email = uniqueEmail();
        var response = register(email, "short");

        assertProblem(
                response,
                "PASSWORD_TOO_SHORT",
                "Пароль должен содержать не менее 8 символов"
        );
        assertThat(userCount(email)).isZero();
        assertFailureAudit("Пароль должен содержать не менее 8 символов");
    }

    @Test
    void registrationRejectsExistingEmailWithoutCreatingAnotherAccount() {
        var email = uniqueEmail();
        assertThat(register(email, "secure-pass-1").getStatusCode()).isEqualTo(HttpStatus.CREATED);

        var response = register(email.toUpperCase(), "secure-pass-2");

        assertProblem(
                response,
                "USER_ALREADY_EXISTS",
                "Пользователь с таким email уже существует"
        );
        assertThat(userCount(email)).isOne();
        assertFailureAudit("Пользователь с таким email уже существует");
    }

    @Test
    void loginIssuesHashedPersistentSessionAndProfileRequiresBearerToken() {
        var email = uniqueEmail();
        assertThat(register(email, "secure-pass-1").getStatusCode()).isEqualTo(HttpStatus.CREATED);

        var login = login(email, "secure-pass-1");

        assertThat(login.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(login.getBody()).isNotNull();
        var body = login.getBody();
        assertThat(body).containsEntry("tokenType", "Bearer").containsEntry("expiresIn", 3600);
        var sessionId = UUID.fromString((String) body.get("sessionId"));
        var accessToken = (String) body.get("accessToken");
        var refreshToken = (String) body.get("refreshToken");

        var session = jdbcTemplate.queryForMap(
                "SELECT token_hash, created_at, last_activity_at, expires_at FROM user_sessions WHERE id = ?",
                sessionId
        );
        assertThat(session.get("token_hash")).isNotEqualTo(refreshToken);
        assertThat(((String) session.get("token_hash"))).hasSize(64);

        var unauthorized = restTemplate.getForEntity(
                "http://localhost:" + port + "/app/v1/auth/me",
                Map.class
        );
        assertAuthProblem(unauthorized, "UNAUTHORIZED", "Сессия недействительна или истекла");

        var headers = new HttpHeaders();
        headers.setBearerAuth(accessToken);
        var profile = restTemplate.exchange(
                "http://localhost:" + port + "/app/v1/auth/me",
                HttpMethod.GET,
                new HttpEntity<>(headers),
                Map.class
        );
        assertThat(profile.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(profile.getBody()).containsEntry("email", email);
        assertThat(profile.getBody()).containsEntry("storageLimitBytes", 10_737_418_240L);
    }

    @Test
    void loginUsesOneErrorMessageForUnknownEmailAndWrongPassword() {
        var email = uniqueEmail();
        assertThat(register(email, "secure-pass-1").getStatusCode()).isEqualTo(HttpStatus.CREATED);

        var wrongPassword = login(email, "not-the-password");
        var unknownEmail = login(uniqueEmail(), "secure-pass-1");

        assertAuthProblem(wrongPassword, "INVALID_CREDENTIALS", "Неверный email или пароль");
        assertAuthProblem(unknownEmail, "INVALID_CREDENTIALS", "Неверный email или пароль");
    }

    @Test
    void refreshExtendsTheSessionInactivityDeadline() {
        var email = uniqueEmail();
        assertThat(register(email, "secure-pass-1").getStatusCode()).isEqualTo(HttpStatus.CREATED);
        var login = login(email, "secure-pass-1");
        var sessionId = UUID.fromString((String) login.getBody().get("sessionId"));
        var refreshToken = (String) login.getBody().get("refreshToken");

        jdbcTemplate.update("""
                UPDATE user_sessions
                SET last_activity_at = CURRENT_TIMESTAMP - INTERVAL '2 days',
                    expires_at = CURRENT_TIMESTAMP + INTERVAL '28 days'
                WHERE id = ?
                """, sessionId);

        var response = restTemplate.postForEntity(
                "http://localhost:" + port + "/app/v1/auth/refresh",
                Map.of("refreshToken", refreshToken),
                Map.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).containsEntry("sessionId", sessionId.toString());
        assertThat(response.getBody()).containsEntry("refreshToken", refreshToken);
        var renewed = jdbcTemplate.queryForMap("""
                SELECT last_activity_at > CURRENT_TIMESTAMP - INTERVAL '1 minute' AS touched,
                       expires_at > CURRENT_TIMESTAMP + INTERVAL '29 days' AS extended
                FROM user_sessions WHERE id = ?
                """, sessionId);
        assertThat(renewed.get("touched")).isEqualTo(true);
        assertThat(renewed.get("extended")).isEqualTo(true);
    }

    @Test
    void logoutRevokesRefreshAndAccessTokens() {
        var email = uniqueEmail();
        assertThat(register(email, "secure-pass-1").getStatusCode()).isEqualTo(HttpStatus.CREATED);
        var login = login(email, "secure-pass-1");
        var sessionId = UUID.fromString((String) login.getBody().get("sessionId"));
        var accessToken = (String) login.getBody().get("accessToken");
        var refreshToken = (String) login.getBody().get("refreshToken");

        var headers = new HttpHeaders();
        headers.setBearerAuth(accessToken);
        headers.set("X-Refresh-Token", refreshToken);
        var logout = restTemplate.exchange(
                "http://localhost:" + port + "/app/v1/auth/logout",
                HttpMethod.POST,
                new HttpEntity<>(headers),
                Void.class
        );

        assertThat(logout.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT revoked_at IS NOT NULL FROM user_sessions WHERE id = ?",
                Boolean.class,
                sessionId
        )).isTrue();

        var profileHeaders = new HttpHeaders();
        profileHeaders.setBearerAuth(accessToken);
        var profile = restTemplate.exchange(
                "http://localhost:" + port + "/app/v1/auth/me",
                HttpMethod.GET,
                new HttpEntity<>(profileHeaders),
                Map.class
        );
        assertAuthProblem(profile, "UNAUTHORIZED", "Сессия недействительна или истекла");

        var refresh = restTemplate.postForEntity(
                "http://localhost:" + port + "/app/v1/auth/refresh",
                Map.of("refreshToken", refreshToken),
                Map.class
        );
        assertAuthProblem(refresh, "UNAUTHORIZED", "Сессия недействительна или истекла");
    }

    @Test
    void refreshRejectsSessionsAfterThirtyDaysOfInactivity() {
        var email = uniqueEmail();
        assertThat(register(email, "secure-pass-1").getStatusCode()).isEqualTo(HttpStatus.CREATED);
        var login = login(email, "secure-pass-1");
        var sessionId = UUID.fromString((String) login.getBody().get("sessionId"));
        var refreshToken = (String) login.getBody().get("refreshToken");
        jdbcTemplate.update("""
                UPDATE user_sessions
                SET created_at = CURRENT_TIMESTAMP - INTERVAL '32 days',
                    last_activity_at = CURRENT_TIMESTAMP - INTERVAL '31 days',
                    expires_at = CURRENT_TIMESTAMP - INTERVAL '1 second'
                WHERE id = ?
                """, sessionId);

        var response = restTemplate.postForEntity(
                "http://localhost:" + port + "/app/v1/auth/refresh",
                Map.of("refreshToken", refreshToken),
                Map.class
        );

        assertAuthProblem(response, "UNAUTHORIZED", "Сессия недействительна или истекла");
    }

    @Test
    void quotaEndpointReportsUsageAndWritesInvalidateTheIndicatorCache() {
        var email = uniqueEmail();
        var registration = register(email, "secure-pass-1");
        var userId = UUID.fromString((String) registration.getBody().get("id"));
        var login = login(email, "secure-pass-1");
        var headers = new HttpHeaders();
        headers.setBearerAuth((String) login.getBody().get("accessToken"));
        var url = "http://localhost:" + port + "/api/user/storage";
        var cacheKey = "user:quota:" + userId;

        var initial = restTemplate.exchange(url, HttpMethod.GET, new HttpEntity<>(headers), Map.class);

        assertThat(initial.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(initial.getBody()).containsEntry("storageUsedBytes", 0);
        assertThat(initial.getBody()).containsEntry("storageLimitBytes", 10_737_418_240L);
        assertThat(((Number) initial.getBody().get("usagePercentage")).doubleValue()).isZero();
        assertThat(cachePort.get(cacheKey)).isPresent();

        quotaService.addUsedBytes(userId, 512);

        assertThat(cachePort.get(cacheKey)).isEmpty();
        var updated = restTemplate.exchange(url, HttpMethod.GET, new HttpEntity<>(headers), Map.class);
        assertThat(updated.getBody()).containsEntry("storageUsedBytes", 512);
        assertThat(((Number) updated.getBody().get("usagePercentage")).doubleValue()).isGreaterThan(0);

        assertThatThrownBy(() -> quotaService.addUsedBytes(userId, 10_737_418_240L))
                .isInstanceOf(StorageQuotaExceededException.class);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT storage_used_bytes FROM dat_users WHERE id = ?",
                Long.class,
                userId
        )).isEqualTo(512);

        quotaService.releaseUsedBytes(userId, 512);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT storage_used_bytes FROM dat_users WHERE id = ?",
                Long.class,
                userId
        )).isZero();
        assertThatThrownBy(() -> quotaService.releaseUsedBytes(userId, 1))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void folderCreationAndListingUseVirtualRootAndInvalidateParentCache() {
        var email = uniqueEmail();
        var registration = register(email, "secure-pass-1");
        var userId = UUID.fromString((String) registration.getBody().get("id"));
        var login = login(email, "secure-pass-1");
        var headers = new HttpHeaders();
        headers.setBearerAuth((String) login.getBody().get("accessToken"));
        var rootUrl = "http://localhost:" + port + "/api/folders";
        var rootCacheKey = FolderService.cacheKey(userId, null);

        var initialListing = restTemplate.exchange(
                rootUrl,
                HttpMethod.GET,
                new HttpEntity<>(headers),
                Map.class
        );
        assertThat(initialListing.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(initialListing.getBody()).containsEntry("totalFolders", 0).containsEntry("totalFiles", 0);
        assertThat(cachePort.get(rootCacheKey)).isPresent();

        var created = restTemplate.exchange(
                rootUrl,
                HttpMethod.POST,
                new HttpEntity<>(Map.of("folderName", "Документы"), headers),
                Map.class
        );

        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(created.getBody())
                .containsEntry("folderName", "Документы")
                .containsEntry("fullPath", "/Документы")
                .containsEntry("parentFolderId", null);
        var folderId = UUID.fromString((String) created.getBody().get("id"));
        assertThat(cachePort.get(rootCacheKey)).isEmpty();

        var listing = restTemplate.exchange(
                rootUrl,
                HttpMethod.GET,
                new HttpEntity<>(headers),
                Map.class
        );
        assertThat(listing.getBody()).containsEntry("totalFolders", 1);
        var folders = (java.util.List<Map<String, Object>>) listing.getBody().get("folders");
        assertThat(folders).hasSize(1);
        assertThat(folders.getFirst())
                .containsEntry("id", folderId.toString())
                .containsEntry("folderName", "Документы")
                .containsEntry("parentFolderId", null);

        var fileId = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO files (
                    id, owner_user_id, name, mime_type, size_bytes, storage_object_key,
                    is_deleted, created_at, updated_at
                )
                VALUES (?, ?, 'monthly-report.pdf', 'application/pdf', 1024, ?, FALSE,
                        CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """, fileId, userId, "test/" + fileId);
        jdbcTemplate.update("""
                INSERT INTO link_files_folders (file_id, folder_id, linked_at)
                VALUES (?, ?, CURRENT_TIMESTAMP)
                """, fileId, folderId);

        var childListing = restTemplate.exchange(
                rootUrl + "?parentId=" + folderId,
                HttpMethod.GET,
                new HttpEntity<>(headers),
                Map.class
        );
        assertThat(childListing.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(childListing.getBody()).containsEntry("totalFiles", 1);
        var files = (java.util.List<Map<String, Object>>) childListing.getBody().get("files");
        assertThat(files).hasSize(1);
        assertThat(files.getFirst())
                .containsEntry("id", fileId.toString())
                .containsEntry("fileName", "monthly-report")
                .containsEntry("fileExtension", "pdf")
                .containsEntry("fileSizeBytes", 1024)
                .containsEntry("category", "DOCUMENT")
                .containsEntry("previewStatus", "PENDING")
                .containsEntry("fullPath", "/Документы/monthly-report.pdf");
    }

    @Test
    void folderCreationRejectsCaseInsensitiveFolderAndFileNameConflicts() {
        var email = uniqueEmail();
        var registration = register(email, "secure-pass-1");
        var userId = UUID.fromString((String) registration.getBody().get("id"));
        var login = login(email, "secure-pass-1");
        var headers = new HttpHeaders();
        headers.setBearerAuth((String) login.getBody().get("accessToken"));
        var url = "http://localhost:" + port + "/api/folders";

        var created = restTemplate.exchange(
                url,
                HttpMethod.POST,
                new HttpEntity<>(Map.of("folderName", "Archive"), headers),
                Map.class
        );
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);

        var folderNameConflict = restTemplate.exchange(
                url,
                HttpMethod.POST,
                new HttpEntity<>(Map.of("folderName", " archive "), headers),
                Map.class
        );
        assertThat(folderNameConflict.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(folderNameConflict.getBody())
                .containsEntry("code", "NAME_CONFLICT")
                .containsEntry("detail", "Объект с таким названием уже существует");

        var fileId = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO files (
                    id, owner_user_id, name, mime_type, size_bytes, storage_object_key,
                    is_deleted, created_at, updated_at
                )
                VALUES (?, ?, 'draft', 'text/plain', 0, ?, FALSE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """, fileId, userId, "test/" + fileId);
        var fileNameConflict = restTemplate.exchange(
                url,
                HttpMethod.POST,
                new HttpEntity<>(Map.of("folderName", "DRAFT"), headers),
                Map.class
        );
        assertThat(fileNameConflict.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(fileNameConflict.getBody()).containsEntry("code", "NAME_CONFLICT");

        var archiveId = UUID.fromString((String) created.getBody().get("id"));
        var nestedFileId = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO files (
                    id, owner_user_id, name, mime_type, size_bytes, storage_object_key,
                    is_deleted, created_at, updated_at
                )
                VALUES (?, ?, 'nested-draft', 'text/plain', 0, ?, FALSE,
                        CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """, nestedFileId, userId, "test/" + nestedFileId);
        jdbcTemplate.update("""
                INSERT INTO link_files_folders (file_id, folder_id, linked_at)
                VALUES (?, ?, CURRENT_TIMESTAMP)
                """, nestedFileId, archiveId);
        var nestedFileNameConflict = restTemplate.exchange(
                url,
                HttpMethod.POST,
                new HttpEntity<>(Map.of(
                        "folderName", "NESTED-DRAFT",
                        "parentFolderId", archiveId.toString()
                ), headers),
                Map.class
        );
        assertThat(nestedFileNameConflict.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(nestedFileNameConflict.getBody()).containsEntry("code", "NAME_CONFLICT");

        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM folders WHERE owner_user_id = ?",
                Integer.class,
                userId
        )).isEqualTo(1);
    }

    private ResponseEntity<Map> login(String email, String password) {
        return restTemplate.postForEntity(
                "http://localhost:" + port + "/app/v1/auth/login",
                Map.of("email", email, "password", password),
                Map.class
        );
    }

    private ResponseEntity<Map> register(String email, String password) {
        return restTemplate.postForEntity(
                "http://localhost:" + port + "/app/v1/auth/register",
                Map.of("email", email, "password", password),
                Map.class
        );
    }

    private static void assertProblem(ResponseEntity<Map> response, String code, String detail) {
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertProblemBody(response, code, detail);
    }

    private static void assertAuthProblem(ResponseEntity<Map> response, String code, String detail) {
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertProblemBody(response, code, detail);
    }

    private static void assertProblemBody(ResponseEntity<Map> response, String code, String detail) {
        assertThat(response.getHeaders().getContentType()).isNotNull();
        assertThat(response.getHeaders().getContentType()
                .isCompatibleWith(MediaType.valueOf("application/problem+json"))).isTrue();
        assertThat(response.getBody()).containsEntry("code", code).containsEntry("detail", detail);
    }

    private long userCount(String email) {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM dat_users WHERE LOWER(email) = LOWER(?)",
                Long.class,
                email
        );
    }

    private void assertFailureAudit(String detail) {
        var count = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM operation_log
                WHERE operation_type = 'USER_REGISTER'
                  AND result_status = 'FAILURE'
                  AND error_message = ?
                """, Long.class, detail);
        assertThat(count).isPositive();
    }

    private static String uniqueEmail() {
        return "user-" + UUID.randomUUID() + "@example.com";
    }
}
