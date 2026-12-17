package ru.trkpo.cloudstorage.application.filesystem;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import ru.trkpo.cloudstorage.application.auth.RegistrationCommand;
import ru.trkpo.cloudstorage.application.auth.RegistrationService;
import ru.trkpo.cloudstorage.application.port.CachePort;
import ru.trkpo.cloudstorage.application.port.ClockPort;
import ru.trkpo.cloudstorage.application.port.StoragePort;
import ru.trkpo.cloudstorage.application.scheduler.ScheduledTaskScheduler;
import ru.trkpo.cloudstorage.application.trash.MoveToTrashCommand;
import ru.trkpo.cloudstorage.application.trash.PermanentDeleteResult;
import ru.trkpo.cloudstorage.application.trash.TrashHardDeleteService;
import ru.trkpo.cloudstorage.application.trash.TrashRecoveryService;
import ru.trkpo.cloudstorage.application.trash.TrashService;
import ru.trkpo.cloudstorage.infrastructure.testing.InMemoryCacheAdapter;
import ru.trkpo.cloudstorage.infrastructure.testing.InMemoryStorageAdapter;
import ru.trkpo.cloudstorage.persistence.entity.FilePreviewStatus;
import ru.trkpo.cloudstorage.persistence.repository.FileRepository;
import ru.trkpo.cloudstorage.persistence.repository.UserRepository;
import ru.trkpo.cloudstorage.web.security.AccessTokenFilter;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.InstanceOfAssertFactories.type;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.datasource.url=${TEST_POSTGRES_URL}",
        "spring.datasource.hikari.connection-init-sql=SET lock_timeout = '2s'"
})
@EnabledIfEnvironmentVariable(named = "TEST_POSTGRES_URL", matches = "jdbc:postgresql:.+")
@AutoConfigureMockMvc(addFilters = false)
@Timeout(10)
class PostgresFilesystemRegressionTest {

    private static final String IP = "127.0.0.1";

    @Autowired private JdbcTemplate jdbc;
    @Autowired private PlatformTransactionManager transactions;
    @Autowired private UserRepository users;
    @Autowired private RegistrationService registration;
    @Autowired private FolderService folders;
    @Autowired private FileUploadService uploads;
    @Autowired private FileRepository files;
    @Autowired private MockMvc mvc;
    @Autowired private StoragePort storage;
    @Autowired private RenameService renames;
    @Autowired private ObjectMoveService moves;
    @Autowired private TrashService trash;
    @Autowired private TrashRecoveryService recovery;
    @Autowired private TrashHardDeleteService hardDelete;
    @MockitoBean private ScheduledTaskScheduler scheduler;

    private UUID userId;

    @BeforeEach
    void registerUser() {
        userId = registration.register(new RegistrationCommand(
                UUID.randomUUID() + "@example.test", "TestPassword123!", "Regression user", IP
        )).id();
    }

    @Test
    void logsFolderAndRenameConflictsWithoutWaitingForTheOwnerLock() {
        createFolder("taken", null);
        UUID other = createFolder("other", null);

        assertThatExceptionOfType(FolderException.class)
                .isThrownBy(() -> createFolder("taken", null))
                .satisfies(error -> assertThat(error.getError()).isEqualTo(FolderError.NAME_CONFLICT));
        assertThatExceptionOfType(FolderException.class)
                .isThrownBy(() -> renames.renameFolder(userId, other, "taken", IP))
                .satisfies(error -> assertThat(error.getError()).isEqualTo(FolderError.NAME_CONFLICT));

        assertThat(jdbc.queryForList("""
                SELECT operation_type FROM operation_log WHERE user_id = ? AND result_status = 'FAILURE'
                """, String.class, userId)).containsExactlyInAnyOrder("FOLDER_CREATE", "FOLDER_RENAME");
    }

    @Test
    void ownerLockStillSerializesConcurrentWrites() {
        var competingTransaction = new TransactionTemplate(transactions);
        competingTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            users.lockOwner(userId);

            assertThatThrownBy(() -> competingTransaction.executeWithoutResult(competingStatus ->
                    jdbc.queryForObject("""
                            SELECT id FROM dat_users WHERE id = ? FOR NO KEY UPDATE NOWAIT
                            """, UUID.class, userId)
            )).rootCause().asInstanceOf(type(java.sql.SQLException.class))
                    .extracting(java.sql.SQLException::getSQLState).isEqualTo("55P03");
        });
    }

    @Test
    void returnsConflictAndSkipWhileMovingTheOtherFileInTheBatch() {
        UUID destination = createFolder("destination", null);
        upload("same.txt", destination, 5);
        UUID source = upload("same.txt", null, 12);
        UUID independent = upload("other.txt", null, 3);

        var result = moves.move(new MoveObjectsCommand(userId, List.of(
                new ObjectReference(MoveObjectType.FILE, source),
                new ObjectReference(MoveObjectType.FILE, independent)
        ), destination, IP));
        assertThat(result.results()).extracting(MoveItemResult::status)
                .containsExactly(ObjectMoveStatus.CONFLICT, ObjectMoveStatus.MOVED);
        assertThat(move(source, destination, MoveConflictResolution.SKIP)).isEqualTo(ObjectMoveStatus.SKIPPED);

        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM operation_log
                WHERE user_id = ? AND operation_type = 'OBJECT_MOVE' AND result_status = 'FAILURE'
                """, Long.class, userId)).isEqualTo(2);
    }

    @Test
    void purgesReplacedFileThenEmptiesItsFolderWithoutDebitingItTwice() {
        UUID root = createFolder("destination", null);
        UUID destination = createFolder("nested", root);
        UUID replaced = upload("same.txt", destination, 5);
        UUID source = upload("same.txt", null, 12);
        upload("keep.txt", null, 3);
        String replacedKey = jdbc.queryForObject(
                "SELECT storage_object_key FROM files WHERE id = ?", String.class, replaced
        );

        assertThat(move(source, destination, MoveConflictResolution.REPLACE)).isEqualTo(ObjectMoveStatus.MOVED);
        assertThat(usedBytes()).isEqualTo(20);
        UUID trashEntry = recovery.list(userId, IP).getFirst().trashEntryId();

        assertThat(hardDelete.deleteOne(userId, trashEntry, IP)).isEqualTo(new PermanentDeleteResult(1, 0, 5));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM files WHERE id = ?", Long.class, replaced)).isZero();
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM link_files_folders WHERE file_id = ?", Long.class, replaced
        )).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM pending_storage_cleanup WHERE object_key = ?
                """, Long.class, replacedKey)).isEqualTo(1);
        assertThat(recovery.list(userId, IP)).isEmpty();
        assertThat(usedBytes()).isEqualTo(15);

        trash.moveToTrash(new MoveToTrashCommand(userId, List.of(), List.of(root), IP));
        assertThat(hardDelete.emptyTrash(userId, IP)).isEqualTo(new PermanentDeleteResult(1, 2, 12));
        assertThat(recovery.list(userId, IP)).isEmpty();
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM folders WHERE owner_user_id = ?", Long.class, userId
        )).isZero();
        assertThat(usedBytes()).isEqualTo(3);
        assertThat(jdbc.queryForObject(
                "SELECT sum(size_bytes) FROM files WHERE owner_user_id = ?", Long.class, userId
        )).isEqualTo(3);
    }

    @Test
    void replacesAnExistingUploadAndAssignsTheFirstFreeCopyName() throws Exception {
        UUID original = upload("Report.txt", null, 8);
        upload("Report (1).txt", null, 1);
        jdbc.update("""
                UPDATE files SET created_at = '2020-01-01T00:00:00Z', updated_at = '2020-01-01T00:00:00Z'
                WHERE id = ?
                """, original);
        String oldKey = storageKey(original);
        byte[] replacement = "new".getBytes(StandardCharsets.UTF_8);
        byte[] copy = "copy".getBytes(StandardCharsets.UTF_8);

        mvc.perform(multipart("/api/files/batch")
                        .file(new MockMultipartFile("files", "report.txt", "text/plain", replacement))
                        .file(new MockMultipartFile("files", "Report.txt", "text/plain", copy))
                        .file(new MockMultipartFile("resolutions", "resolutions.json", "application/json", """
                                [{"action":"REPLACE","replaceFileId":"%s"},{"action":"COPY"}]
                                """.formatted(original).getBytes(StandardCharsets.UTF_8)))
                        .requestAttr(AccessTokenFilter.AUTHENTICATED_USER_ID, userId))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$[0].id").value(original.toString()))
                .andExpect(jsonPath("$[0].fileName").value("Report"))
                .andExpect(jsonPath("$[0].createdAt").value("2020-01-01T00:00:00Z"))
                .andExpect(jsonPath("$[1].fileName").value("Report (2)"));

        assertThat(usedBytes()).isEqualTo(8);
        String newKey = storageKey(original);
        assertThat(newKey).startsWith(oldKey + "-").doesNotContain(oldKey + "/");
        try (var content = storage.retrieve(newKey)) {
            assertThat(content.readAllBytes()).isEqualTo(replacement);
        }
        assertThat(jdbc.queryForObject("""
                SELECT updated_at > created_at FROM files WHERE id = ?
                """, Boolean.class, original)).isTrue();
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM pending_storage_cleanup WHERE object_key = ?", Long.class, oldKey
        )).isEqualTo(1);
        assertThat(files.updatePreviewStatus(original, oldKey, FilePreviewStatus.READY, "obsolete-preview")).isZero();
    }

    @Test
    void rollsBackAReplacementWhenAnotherUploadInTheBatchFails() {
        UUID destination = createFolder("Destination", null);
        UUID original = upload("report.txt", destination, 8);
        String oldKey = storageKey(original);
        var replacement = new UploadFileCommand(
                userId, destination, "report.txt", "text/plain", 2, () -> new ByteArrayInputStream(new byte[2]), IP
        );
        var failingUpload = new UploadFileCommand(userId, destination, "broken.txt", "text/plain", 1, () -> {
            throw new IOException("Upload stream stopped");
        }, IP);

        assertThatExceptionOfType(UploadException.class)
                .isThrownBy(() -> uploads.uploadBatch(
                        List.of(replacement, failingUpload),
                        List.of(new UploadResolution(UploadResolution.Action.REPLACE, original), UploadResolution.CREATE)
                ))
                .satisfies(error -> assertThat(error.getError()).isEqualTo(UploadError.FILE_READ_FAILED));
        assertThat(storageKey(original)).isEqualTo(oldKey);
        assertThat(storage.size(oldKey)).isEqualTo(8);
        assertThat(usedBytes()).isEqualTo(8);
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM pending_storage_cleanup WHERE object_key = ?", Long.class, oldKey
        )).isZero();
    }

    private String storageKey(UUID fileId) {
        return jdbc.queryForObject("SELECT storage_object_key FROM files WHERE id = ?", String.class, fileId);
    }

    private UUID createFolder(String name, UUID parent) {
        return folders.create(new CreateFolderCommand(userId, name, parent, IP)).id();
    }

    private UUID upload(String name, UUID parent, int size) {
        return uploads.upload(new UploadFileCommand(
                userId, parent, name, "text/plain", size, () -> new ByteArrayInputStream(new byte[size]), IP
        )).id();
    }

    private ObjectMoveStatus move(UUID file, UUID destination, MoveConflictResolution resolution) {
        var object = new ObjectReference(MoveObjectType.FILE, file, resolution, null);
        return moves.move(new MoveObjectsCommand(userId, List.of(object), destination, IP))
                .results().getFirst().status();
    }

    private long usedBytes() {
        return jdbc.queryForObject("SELECT storage_used_bytes FROM dat_users WHERE id = ?", Long.class, userId);
    }

    @TestConfiguration
    static class TestAdapters {

        @Bean
        @Primary
        StoragePort inMemoryStorage() {
            return new InMemoryStorageAdapter();
        }

        @Bean
        @Primary
        CachePort inMemoryCache(ClockPort clock) {
            return new InMemoryCacheAdapter(clock);
        }
    }
}
