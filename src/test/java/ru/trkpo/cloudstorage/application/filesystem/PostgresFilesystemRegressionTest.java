package ru.trkpo.cloudstorage.application.filesystem;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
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
import ru.trkpo.cloudstorage.application.download.DownloadException;
import ru.trkpo.cloudstorage.application.download.SharedLinkService;
import ru.trkpo.cloudstorage.application.port.CachePort;
import ru.trkpo.cloudstorage.application.port.ClockPort;
import ru.trkpo.cloudstorage.application.port.StoragePort;
import ru.trkpo.cloudstorage.application.port.StoragePortException;
import ru.trkpo.cloudstorage.application.quota.QuotaService;
import ru.trkpo.cloudstorage.application.quota.StorageQuotaExceededException;
import ru.trkpo.cloudstorage.application.scheduler.ScheduledTaskScheduler;
import ru.trkpo.cloudstorage.application.storage.FolderListingStorage;
import ru.trkpo.cloudstorage.application.trash.MoveToTrashCommand;
import ru.trkpo.cloudstorage.application.trash.PermanentDeleteResult;
import ru.trkpo.cloudstorage.application.trash.StorageCleanupQueue;
import ru.trkpo.cloudstorage.application.trash.TrashHardDeleteService;
import ru.trkpo.cloudstorage.application.trash.TrashRecoveryService;
import ru.trkpo.cloudstorage.application.trash.TrashService;
import ru.trkpo.cloudstorage.infrastructure.testing.InMemoryCacheAdapter;
import ru.trkpo.cloudstorage.infrastructure.testing.InMemoryStorageAdapter;
import ru.trkpo.cloudstorage.persistence.entity.FileEntity;
import ru.trkpo.cloudstorage.persistence.entity.FilePreviewStatus;
import ru.trkpo.cloudstorage.persistence.repository.FileRepository;
import ru.trkpo.cloudstorage.persistence.repository.UserRepository;
import ru.trkpo.cloudstorage.web.security.AccessTokenFilter;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.InstanceOfAssertFactories.type;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "server.address=127.0.0.1",
        // Exercise the real servlet size limit without sending a multi-gigabyte file.
        "spring.servlet.multipart.max-file-size=1MB",
        "spring.datasource.url=${TEST_POSTGRES_URL}",
        "spring.datasource.hikari.connection-init-sql=SET lock_timeout = '2s'"
})
@EnabledIfEnvironmentVariable(named = "TEST_POSTGRES_URL", matches = "jdbc:postgresql:.+")
@AutoConfigureMockMvc(addFilters = false)
@Timeout(10)
class PostgresFilesystemRegressionTest {

    private static final String IP = "127.0.0.1";

    @LocalServerPort private int port;
    @Autowired private ObjectMapper json;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private SharedLinkService shares;
    @Autowired private ObjectCopyService copies;
    @Autowired private PlatformTransactionManager transactions;
    @Autowired private UserRepository users;
    @Autowired private RegistrationService registration;
    @Autowired private FolderService folders;
    @Autowired private FileUploadService uploads;
    @Autowired private FileRepository files;
    @Autowired private MockMvc mvc;
    @Autowired private StoragePort storage;
    @Autowired private CachePort cache;
    @Autowired private QuotaService quota;
    @Autowired private StorageCleanupQueue cleanupQueue;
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
    void renameUsesTheCurrentNameByIdAndPreservesTheTimestampForAnUnchangedCopy() {
        UUID file = upload("original.txt", null, 3);
        renames.renameFile(userId, file, "other.txt", IP);
        renames.renameFile(userId, file, "original.txt", IP);
        assertThat(files.findById(file).orElseThrow().getName()).isEqualTo("original.txt");

        UUID copy = upload("original (1).txt", null, 3);
        var before = files.findById(copy).orElseThrow().getUpdatedAt();
        renames.renameFile(userId, copy, "original (1)", IP);
        var after = files.findById(copy).orElseThrow();
        assertThat(after.getName()).isEqualTo("original (1).txt");
        assertThat(after.getUpdatedAt()).isEqualTo(before);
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

    @Test
    void purgingParentPreservesSeparateFileAndFolderEntries() {
        UUID parent = createFolder("P", null);
        UUID child = createFolder("C", parent);
        UUID file = upload("a.txt", parent, 5);
        upload("b.txt", parent, 7);
        upload("c.txt", child, 3);
        trash.moveToTrash(new MoveToTrashCommand(userId, List.of(file), List.of(child), IP));
        trash.moveToTrash(new MoveToTrashCommand(userId, List.of(), List.of(parent), IP));
        var parentEntry = recovery.list(userId, IP).stream().filter(e -> e.objectId().equals(parent))
                .findFirst().orElseThrow();
        assertThat(parentEntry.sizeBytes()).isEqualTo(7);
        assertThat(hardDelete.deleteOne(userId, parentEntry.trashEntryId(), IP))
                .isEqualTo(new PermanentDeleteResult(1, 1, 7));
        assertThat(usedBytes()).isEqualTo(8);
        var entries = recovery.list(userId, IP);
        assertThat(entries).hasSize(2);
        for (var entry : entries) {
            assertThat(recovery.restore(userId, entry.trashEntryId(), IP).restoredToRoot()).isTrue();
        }
        assertThat(usedBytes()).isEqualTo(8);
        assertThat(files.findById(file)).isPresent();
    }

    @Test
    void newFolderWithSamePathAsTrashIsAnIndependentDestination() {
        UUID old = createFolder("again", null);
        trash.moveToTrash(new MoveToTrashCommand(userId, List.of(), List.of(old), IP));
        UUID next = createFolder("again", null);
        UUID file = upload("active.txt", null, 2);
        copies.copy(new CopyObjectsCommand(userId, List.of(new ObjectReference(MoveObjectType.FILE, file)), next, IP));
        assertThat(usedBytes()).isEqualTo(4);
    }

    @Test
    void publicFileFollowsIdAndIsHiddenUntilRestore() throws Exception {
        UUID file = upload("old.txt", null, 3);
        var link = shares.create(userId, file, false, null);
        renames.renameFile(userId, file, "new.txt", IP);
        move(file, createFolder("destination", null), null);
        mvc.perform(get(link.path())).andExpect(status().isOk()).andExpect(content().bytes(new byte[3]));
        trash.moveToTrash(new MoveToTrashCommand(userId, List.of(file), List.of(), IP));
        mvc.perform(get(link.path())).andExpect(status().isNotFound())
                .andExpect(content().string("Ссылка не найдена или истекла"));
        recovery.restore(userId, recovery.list(userId, IP).getFirst().trashEntryId(), IP);
        mvc.perform(get(link.path())).andExpect(status().isOk());
        shares.revoke(userId, link.id());
        mvc.perform(get(link.path())).andExpect(status().isNotFound());
    }

    @Test
    @Timeout(45)
    void multipartParserDistinguishesMalformedNamesAndOversizedFiles() throws Exception {
        var base = URI.create("http://127.0.0.1:" + port);
        var client = HttpClient.newHttpClient();
        String credentials = json.writeValueAsString(java.util.Map.of(
                "email", users.findById(userId).orElseThrow().getEmail(), "password", "TestPassword123!"));
        var login = HttpRequest.newBuilder(base.resolve("/app/v1/auth/login"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(credentials)).build();
        var loggedIn = client.send(login, HttpResponse.BodyHandlers.ofString());
        assertThat(loggedIn.statusCode()).isEqualTo(200);
        var batch = HttpRequest.newBuilder(base.resolve("/api/files/batch"))
                .header("Authorization", "Bearer " + json.readTree(loggedIn.body()).get("accessToken").asText())
                .header("Content-Type", "multipart/form-data; boundary=example");
        String template = "--example\r\nContent-Disposition: form-data; name=\"files\"; filename=\"file\"; "
                + "filename*=UTF-8''%s\r\nContent-Type: text/plain\r\n\r\n%s\r\n--example--\r\n";

        var malformed = batch.POST(HttpRequest.BodyPublishers.ofString(
                template.formatted("copy%20(1).txt", "data"))).build();
        var invalid = client.send(malformed, HttpResponse.BodyHandlers.ofString());
        assertThat(invalid.statusCode()).as(invalid.body()).isEqualTo(400);
        assertThat(json.readTree(invalid.body()).get("code").asText()).isEqualTo("INVALID_BATCH");

        var oversized = batch.POST(HttpRequest.BodyPublishers.ofString(
                template.formatted("large.txt", "a".repeat(1024 * 1024 + 1)))).build();
        var rejected = client.send(oversized, HttpResponse.BodyHandlers.ofString());
        assertThat(rejected.statusCode()).as(rejected.body()).isEqualTo(413);
        assertThat(json.readTree(rejected.body()).get("code").asText()).isEqualTo("BATCH_TOO_LARGE");
        assertThat(usedBytes()).isZero();
    }

    @Test
    @Timeout(45)
    void realHttpHandlesLongPasswordUnicodeMultipartAndAnonymousShare() throws Exception {
        var base = URI.create("http://127.0.0.1:" + port);
        var client = HttpClient.newHttpClient();
        String credentials = json.writeValueAsString(java.util.Map.of(
                "email", UUID.randomUUID() + "@example.test", "password", "я".repeat(270_000)));
        var register = HttpRequest.newBuilder(base.resolve("/app/v1/auth/register"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(credentials)).build();
        var result = client.send(register, HttpResponse.BodyHandlers.ofString());
        assertThat(result.statusCode()).isEqualTo(201);
        var login = HttpRequest.newBuilder(base.resolve("/app/v1/auth/login"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(credentials)).build();
        var loggedIn = client.send(login, HttpResponse.BodyHandlers.ofString());
        assertThat(loggedIn.statusCode()).isEqualTo(200);
        String auth = "Bearer " + json.readTree(loggedIn.body()).get("accessToken").asText();

        String stem = "я".repeat(247) + " (1)";
        String filename = java.net.URLEncoder.encode(stem + ".txt", StandardCharsets.UTF_8).replace("+", "%20");
        String body = "--example\r\nContent-Disposition: form-data; name=\"files\"; filename=\"file\"; "
                + "filename*=UTF-8''" + filename + "\r\nContent-Type: text/plain\r\n\r\nhello\r\n--example--\r\n";
        var upload = HttpRequest.newBuilder(base.resolve("/api/files/batch"))
                .header("Authorization", auth).header("Content-Type", "multipart/form-data; boundary=example")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
        var uploaded = client.send(upload, HttpResponse.BodyHandlers.ofString());
        assertThat(uploaded.statusCode()).as(uploaded.body()).isEqualTo(201);
        var file = json.readTree(uploaded.body()).get(0);
        assertThat(file.get("fileName").asText()).isEqualTo(stem);
        var create = HttpRequest.newBuilder(base.resolve("/app/v1/share/file/" + file.get("id").asText()))
                .header("Authorization", auth).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{}")).build();
        var created = client.send(create, HttpResponse.BodyHandlers.ofString());
        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
        var url = base.resolve(json.readTree(created.body()).get("path").asText());
        var download = client.send(HttpRequest.newBuilder(url).GET().build(), HttpResponse.BodyHandlers.ofString());
        assertThat(download.statusCode()).isEqualTo(200);
        assertThat(download.body()).isEqualTo("hello");
    }

    @Test
    void restoreIsRejectedAfterDeadlineEvenBeforeSchedulerRuns() {
        var file = upload("expired.txt", null, 2);
        trash.moveToTrash(new MoveToTrashCommand(userId, List.of(file), List.of(), IP));
        var entry = recovery.list(userId, IP).getFirst().trashEntryId();
        jdbc.update("""
                UPDATE trash_bin SET deleted_at = now() - interval '31 days',
                auto_delete_at = now() - interval '1 day' WHERE id = ?
                """, entry);
        assertThatThrownBy(() -> recovery.restore(userId, entry, IP))
                .isInstanceOf(ru.trkpo.cloudstorage.application.trash.TrashException.class);
        assertThat(usedBytes()).isEqualTo(2);
        hardDelete.deleteExpiredEntries(userId, List.of(entry));
        assertThat(usedBytes()).isZero();
    }

    @Test
    void renamedFileInMoveConflictInheritsItsExtension() {
        var folder = createFolder("target", null);
        var file = upload("old.txt", null, 2);
        upload("old.txt", folder, 3);
        var object = new ObjectReference(MoveObjectType.FILE, file, MoveConflictResolution.RENAME, "new");
        moves.move(new MoveObjectsCommand(userId, List.of(object), folder, IP));
        assertThat(files.findById(file).orElseThrow().getName()).isEqualTo("new.txt");
    }

    @Test
    void committedWriteCancelsOutstandingListingAndQuotaFills() {
        String listingKey = FolderListingStorage.cacheKey(userId, null);
        String quotaKey = "user:quota:" + userId;
        var oldListing = cache.beginFill(listingKey, Duration.ofMinutes(5));
        var oldQuota = cache.beginFill(quotaKey, Duration.ofMinutes(5));

        upload("new.txt", null, 3);

        oldListing.publish("stale");
        oldQuota.publish("0:5");
        assertThat(cache.get(listingKey)).isEmpty();
        assertThat(cache.get(quotaKey)).isEmpty();
        assertThat(folders.list(userId, null, IP).totalFiles()).isOne();
        assertThat(quota.getQuota(userId).usedBytes()).isEqualTo(3);
        assertThat(cache.get(quotaKey)).hasValueSatisfying(value -> assertThat(value).startsWith("3:"));
    }

    @Test
    void cachedListingCannotReopenATrashedFolder() {
        UUID folderId = createFolder("private", null);
        // A child folder has no asynchronous preview update that could evict the sample listing.
        createFolder("secret", folderId);
        String key = FolderListingStorage.cacheKey(userId, folderId);
        assertThat(folders.list(userId, folderId, IP).totalFolders()).isOne();
        String stale = cache.get(key).orElseThrow();

        trash.moveToTrash(new MoveToTrashCommand(userId, List.of(), List.of(folderId), IP));
        assertThat(cache.get(key)).isEmpty();
        cache.beginFill(key, Duration.ofMinutes(5)).publish(stale);

        assertThatExceptionOfType(FolderException.class)
                .isThrownBy(() -> folders.list(userId, folderId, IP))
                .satisfies(error -> assertThat(error.getError()).isEqualTo(FolderError.TARGET_FOLDER_NOT_FOUND));
    }

    @Test
    void admissionChecksIgnoreStaleQuotaSnapshots() {
        long limit = quota.getQuota(userId).limitBytes();
        upload("existing.txt", null, 3);
        cache.beginFill("user:quota:" + userId, Duration.ofMinutes(5)).publish("0:" + limit);

        assertThat(quota.getQuota(userId).usedBytes()).isZero();
        quota.ensureAvailable(userId, limit - 3);
        assertThatExceptionOfType(StorageQuotaExceededException.class)
                .isThrownBy(() -> quota.ensureAvailable(userId, limit - 2));
    }

    @Test
    void staleReaderCannotReplaceANewerFillAfterInvalidation() {
        String key = FolderListingStorage.cacheKey(userId, null);
        var first = cache.beginFill(key, Duration.ofMinutes(1));
        cache.evict(key);
        var second = cache.beginFill(key, Duration.ofMinutes(1));
        first.publish("stale");
        assertThat(cache.get(key)).isEmpty();
        second.publish("fresh");
        assertThat(cache.get(key)).contains("fresh");
    }

    @Test
    void restoringAFilePreservesPreviewPublishedByAConcurrentTransaction() {
        var id = UUID.randomUUID();
        var key = "files/" + id;
        var now = Instant.now();
        files.saveAndFlush(new FileEntity(id, users.findById(userId).orElseThrow(), "a.png", "image/png",
                5, null, key, true, now, now));
        var preview = new TransactionTemplate(transactions);
        preview.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            var stale = files.findById(id).orElseThrow();
            preview.executeWithoutResult(other -> assertThat(
                    files.updatePreviewStatus(id, key, FilePreviewStatus.READY, "ready.webp")
            ).isOne());
            stale.restore("restored.png", now.plusSeconds(5));
        });

        assertThat(files.updatePreviewStatus(id, key, FilePreviewStatus.FAILED, null)).isZero();
        var restored = files.findById(id).orElseThrow();
        assertThat(restored.isDeleted()).isFalse();
        assertThat(restored.getName()).isEqualTo("restored.png");
        assertThat(restored.getPreviewStatus()).isEqualTo(FilePreviewStatus.READY);
        assertThat(restored.getPreviewStorageKey()).isEqualTo("ready.webp");
    }

    @Test
    void failedStorageDeleteIsQueuedOutsideTheRolledBackTransaction() {
        String key = "files/" + UUID.randomUUID();
        StoragePort unavailable = mock(StoragePort.class);
        doThrow(new StoragePortException("offline")).when(unavailable).delete(key);
        var cleanup = new StorageRollbackCleanup(unavailable, cleanupQueue);
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            cleanup.trackNewObject(key);
            status.setRollbackOnly();
        });

        assertThat(jdbc.queryForObject("SELECT count(*) FROM pending_storage_cleanup WHERE object_key = ?",
                Long.class, key)).isOne();
    }

    @Test
    void onlyOneConcurrentRevocationSucceeds() throws Exception {
        var id = shares.create(userId, upload("shared.txt", null, 4), false, null).id();
        var start = new CyclicBarrier(2);
        Callable<Integer> revoke = () -> {
            start.await();
            try {
                shares.revoke(userId, id);
                return 204;
            } catch (DownloadException failure) {
                return failure.status();
            }
        };
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var one = pool.submit(revoke);
            var two = pool.submit(revoke);
            assertThat(List.of(one.get(), two.get())).containsExactlyInAnyOrder(204, 404);
        }
    }

    @Test
    void publicDownloadRechecksRevocationAfterWaitingForTheOwner() throws Exception {
        var link = shares.create(userId, upload("shared.txt", null, 4), false, null);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var response = new TransactionTemplate(transactions).execute(transaction -> {
                users.lockOwner(userId);
                var pending = pool.submit(() -> mvc.perform(get(link.path())).andReturn().getResponse());
                awaitBlockedConnection();
                shares.revoke(userId, link.id());
                return pending;
            });
            assertThat(response.get().getStatus()).isEqualTo(404);
        }
    }

    @Test
    void invalidPreviewRangeKeepsTheProblemBodyAndContentRange() throws Exception {
        var file = uploads.upload(new UploadFileCommand(userId, null, "hello.txt", "text/plain", 5,
                () -> new ByteArrayInputStream("hello".getBytes(StandardCharsets.UTF_8)), IP));
        mvc.perform(get("/api/files/{id}/preview", file.id())
                        .header("Range", "bytes=10-11")
                        .requestAttr(AccessTokenFilter.AUTHENTICATED_USER_ID, userId))
                .andExpect(status().is(416))
                .andExpect(header().string("Content-Range", "bytes */5"))
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.type").value("about:blank"))
                .andExpect(jsonPath("$.status").value(416))
                .andExpect(jsonPath("$.code").value("RANGE_NOT_SATISFIABLE"))
                .andExpect(jsonPath("$.detail").value("Запрошенный диапазон байтов недопустим"))
                .andExpect(jsonPath("$.cause").doesNotExist());
    }

    @Test
    void nestedRenamesUseTheUpdatedPathInTheSameTransaction() {
        var parent = createFolder("before", null);
        var child = createFolder("child", parent);
        var leaf = createFolder("leaf", child);

        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            renames.renameFolder(userId, parent, "after", IP);
            renames.renameFolder(userId, child, "renamed", IP);
        });

        assertThat(folderPath(child)).isEqualTo("/after/renamed");
        assertThat(folderPath(leaf)).isEqualTo("/after/renamed/leaf");
    }

    @Test
    void rollingBackRenameRestoresTheWholeSubtreeAndTheCachedListing() {
        var parent = createFolder("parent", null);
        var child = createFolder("child", parent);
        var before = folders.list(userId, parent, IP);

        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            renames.renameFolder(userId, parent, "new", IP);
            assertThat(folderPath(child)).isEqualTo("/new/child");
            status.setRollbackOnly();
        });

        assertThat(folderPath(parent)).isEqualTo("/parent");
        assertThat(folderPath(child)).isEqualTo("/parent/child");
        assertThat(folders.list(userId, parent, IP)).isEqualTo(before);
        assertNoSuccessLog("FOLDER_RENAME");
    }

    @Test
    void aReplacedTargetCannotBeMovedAgainFromThePersistenceContext() {
        var destination = createFolder("target", null);
        var source = upload("same.txt", null, 4);
        var victim = upload("same.txt", destination, 7);
        var replace = new ObjectReference(MoveObjectType.FILE, source, MoveConflictResolution.REPLACE, null);
        var renameVictim = new ObjectReference(MoveObjectType.FILE, victim, MoveConflictResolution.RENAME, "other");

        assertThatExceptionOfType(ObjectMoveException.class)
                .isThrownBy(() -> moves.move(new MoveObjectsCommand(
                        userId, List.of(replace, renameVictim), destination, IP)))
                .satisfies(e -> assertThat(e.getError()).isEqualTo(ObjectMoveError.OBJECT_NOT_FOUND));

        assertThat(recovery.list(userId, IP)).isEmpty();
        assertThat(files.findActiveInRoot(userId)).extracting(FileEntity::getId).containsExactly(source);
        assertThat(files.findActiveInFolder(userId, destination)).extracting(FileEntity::getId).containsExactly(victim);
        assertNoSuccessLog("OBJECT_MOVE");
        assertNoSuccessLog("TRASH_MOVE");
    }

    @Test
    void lateBatchFailureRollsBackReplacementOfANonEmptyFolder() {
        var target = createFolder("target", null);
        var victim = createFolder("docs", target);
        var child = upload("old.txt", victim, 7);
        var source = createFolder("docs", null);
        var nested = createFolder("nested", source);
        var replace = new ObjectReference(MoveObjectType.FOLDER, source, MoveConflictResolution.REPLACE, null);
        var missing = new ObjectReference(MoveObjectType.FILE, UUID.randomUUID());

        assertThatExceptionOfType(ObjectMoveException.class)
                .isThrownBy(() -> moves.move(new MoveObjectsCommand(userId, List.of(replace, missing), target, IP)))
                .satisfies(e -> assertThat(e.getError()).isEqualTo(ObjectMoveError.OBJECT_NOT_FOUND));

        assertThat(recovery.list(userId, IP)).isEmpty();
        assertThat(folderPath(nested)).isEqualTo("/docs/nested");
        assertThat(folderPath(victim)).isEqualTo("/target/docs");
        assertThat(files.findById(child).orElseThrow().isDeleted()).isFalse();
        assertNoSuccessLog("OBJECT_MOVE");
        assertNoSuccessLog("TRASH_MOVE");
    }

    @Test
    void lateCopyRollbackRemovesEveryBlobAndRevertsQuotaAndLog() {
        var first = upload("first.txt", null, 9);
        var second = upload("second.txt", null, 4);
        var target = createFolder("target", null);
        var command = new CopyObjectsCommand(userId, List.of(
                new ObjectReference(MoveObjectType.FILE, first),
                new ObjectReference(MoveObjectType.FILE, second)), target, IP);

        var keys = new TransactionTemplate(transactions).execute(status -> {
            var created = copies.copy(command).results().stream().map(item -> storageKey(item.id())).toList();
            assertThat(created).hasSize(2).allMatch(storage::exists);
            assertThat(usedBytes()).isEqualTo(26);
            status.setRollbackOnly();
            return created;
        });

        assertThat(keys).noneMatch(storage::exists);
        assertThat(files.findActiveInFolder(userId, target)).isEmpty();
        assertThat(usedBytes()).isEqualTo(13);
        assertThat(storage.size(storageKey(first))).isEqualTo(9);
        assertThat(storage.size(storageKey(second))).isEqualTo(4);
        assertNoSuccessLog("OBJECT_COPY");
    }

    @Test
    void deleteWaitsForMoveAndRecordsTheDestinationPath() throws Exception {
        var target = createFolder("target", null);
        var source = upload("file.txt", null, 5);
        deleteWhileCommitting(source, () -> assertThat(move(source, target, null)).isEqualTo(ObjectMoveStatus.MOVED));
        assertThat(recovery.list(userId, IP)).extracting(item -> item.originalPath())
                .containsExactly("/target/file.txt");
    }

    @Test
    void deleteWaitsForCopyAndLeavesTheNewContentAvailable() throws Exception {
        var target = createFolder("target", null);
        var source = upload("file.txt", null, 5);
        deleteWhileCommitting(source, () -> copies.copy(new CopyObjectsCommand(
                userId, List.of(new ObjectReference(MoveObjectType.FILE, source)), target, IP)));
        var copy = files.findActiveInFolder(userId, target).getFirst();
        assertThat(copy.getId()).isNotEqualTo(source);
        assertThat(storage.size(copy.getStorageObjectKey())).isEqualTo(5);
        assertThat(recovery.list(userId, IP)).extracting(item -> item.objectId()).containsExactly(source);
    }

    private void deleteWhileCommitting(UUID fileId, Runnable operation) throws Exception {
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var deletion = new TransactionTemplate(transactions).execute(status -> {
                operation.run();
                var pending = pool.submit(() -> trash.moveToTrash(
                        new MoveToTrashCommand(userId, List.of(fileId), List.of(), IP)));
                awaitBlockedConnection();
                return pending;
            });
            deletion.get();
        }
    }

    private void awaitBlockedConnection() {
        // The check must run on the connection holding the lock.
        await().pollInSameThread().pollInterval(Duration.ofMillis(20))
                .atMost(Duration.ofMillis(1500)).until(() -> jdbc.queryForObject("""
                        SELECT EXISTS (SELECT 1 FROM pg_locks WHERE NOT granted
                            AND pg_backend_pid() = ANY(pg_blocking_pids(pid)))
                        """, Boolean.class));
    }

    private String folderPath(UUID id) {
        return jdbc.queryForObject("SELECT full_path FROM folders WHERE id = ?", String.class, id);
    }

    private void assertNoSuccessLog(String operation) {
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM operation_log
                WHERE user_id = ? AND operation_type = ? AND result_status = 'SUCCESS'
                """, Long.class, userId, operation)).isZero();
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
    @ConditionalOnProperty(name = "test.live-storage", havingValue = "false", matchIfMissing = true)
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
