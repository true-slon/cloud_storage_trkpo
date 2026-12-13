package ru.trkpo.cloudstorage;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpStatus;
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
}
