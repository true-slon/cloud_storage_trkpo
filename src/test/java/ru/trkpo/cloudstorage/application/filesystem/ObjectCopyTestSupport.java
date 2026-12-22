package ru.trkpo.cloudstorage.application.filesystem;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import ru.trkpo.cloudstorage.application.audit.OperationLogService;
import ru.trkpo.cloudstorage.application.port.ClockPort;
import ru.trkpo.cloudstorage.application.port.IdGeneratorPort;
import ru.trkpo.cloudstorage.application.port.StoragePort;
import ru.trkpo.cloudstorage.application.port.StoragePortException;
import ru.trkpo.cloudstorage.application.quota.QuotaService;
import ru.trkpo.cloudstorage.application.storage.FileStorage;
import ru.trkpo.cloudstorage.application.storage.FolderListingStorage;
import ru.trkpo.cloudstorage.application.storage.FolderStorage;
import ru.trkpo.cloudstorage.application.storage.TrashStorage;
import ru.trkpo.cloudstorage.application.storage.UserStorage;
import ru.trkpo.cloudstorage.application.trash.StorageCleanupQueue;
import ru.trkpo.cloudstorage.persistence.entity.FileEntity;
import ru.trkpo.cloudstorage.persistence.entity.FolderEntity;
import ru.trkpo.cloudstorage.persistence.entity.UserEntity;
import ru.trkpo.cloudstorage.persistence.repository.FileFolderLinkRepository;
import ru.trkpo.cloudstorage.persistence.repository.FileRepository;
import ru.trkpo.cloudstorage.persistence.repository.FolderRepository;
import ru.trkpo.cloudstorage.persistence.repository.TrashEntryRepository;
import ru.trkpo.cloudstorage.persistence.repository.UserRepository;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

abstract class ObjectCopyTestSupport {

    protected final FileRepository fileRepository = mock(FileRepository.class);
    protected final FileFolderLinkRepository linkRepository = mock(FileFolderLinkRepository.class);
    protected final FolderRepository folderRepository = mock(FolderRepository.class);
    protected final TrashEntryRepository trashRepository = mock(TrashEntryRepository.class);
    protected final UserRepository userRepository = mock(UserRepository.class);
    protected final QuotaService quotaService = mock(QuotaService.class);
    protected final FolderListingStorage listings = mock(FolderListingStorage.class);
    protected final IdGeneratorPort idGenerator = mock(IdGeneratorPort.class);
    protected final ClockPort clock = mock(ClockPort.class);
    protected final OperationLogService operationLogService = mock(OperationLogService.class);
    protected final TrackingStorage storage = new TrackingStorage();
    protected final ApplicationEventPublisher eventPublisher = mock(ApplicationEventPublisher.class);
    protected final ObjectCopyService service = new ObjectCopyService(
            new FileStorage(fileRepository, linkRepository),
            new FolderStorage(folderRepository, fileRepository),
            new TrashStorage(trashRepository),
            new UserStorage(userRepository),
            storage,
            quotaService,
            listings,
            idGenerator,
            clock,
            operationLogService,
            eventPublisher,
            new CopyNameGenerator(),
            new StorageRollbackCleanup(storage, mock(StorageCleanupQueue.class))
    );

    protected final UUID userId = UUID.randomUUID();
    protected final UUID destinationId = UUID.randomUUID();
    protected final Instant now = Instant.parse("2026-01-02T03:04:05Z");
    protected final UserEntity owner = new UserEntity(userId, "user@example.test", "hash", "User", 100_000, now);
    protected final FolderEntity destination = folder(destinationId, null, "target", "/target");
    private final AtomicInteger generatedIds = new AtomicInteger();

    @BeforeEach
    protected void setUp() {
        when(folderRepository.findByIdAndOwner_Id(destinationId, userId)).thenReturn(Optional.of(destination));
        when(trashRepository.findTrashedFolderIdsByOwnerId(userId)).thenReturn(List.of());
        when(trashRepository.findTrashedFileIdsByOwnerId(userId)).thenReturn(List.of());
        when(userRepository.getReferenceById(userId)).thenReturn(owner);
        when(idGenerator.nextId()).thenAnswer(ignored ->
                UUID.nameUUIDFromBytes(("copy-" + generatedIds.incrementAndGet()).getBytes(StandardCharsets.UTF_8)));
        when(clock.now()).thenReturn(now);
    }

    protected CopyObjectsCommand command(ObjectReference... objects) {
        return new CopyObjectsCommand(userId, List.of(objects), destinationId, "127.0.0.1");
    }

    protected ObjectCopyService transactionalService() {
        return inTransaction(new RecordingTransactionManager());
    }

    protected ObjectCopyService inTransaction(RecordingTransactionManager transactionManager) {
        ProxyFactory proxyFactory = new ProxyFactory(service);
        proxyFactory.setProxyTargetClass(true);
        proxyFactory.addAdvice(new TransactionInterceptor(
                transactionManager,
                new AnnotationTransactionAttributeSource()
        ));
        return (ObjectCopyService) proxyFactory.getProxy();
    }

    protected FileEntity file(UUID id, String name, String key, long size, boolean deleted) {
        return new FileEntity(
                id,
                owner,
                name,
                "text/plain",
                size,
                "checksum-" + id,
                key,
                deleted,
                now.minusSeconds(100),
                now.minusSeconds(50)
        );
    }

    protected FolderEntity folder(UUID id, FolderEntity parent, String name, String fullPath) {
        return new FolderEntity(id, owner, parent, name, fullPath, 0, now.minusSeconds(100), now.minusSeconds(50));
    }

    protected static class RecordingTransactionManager extends AbstractPlatformTransactionManager {

        protected int committed;
        protected int rolledBack;

        @Override
        protected Object doGetTransaction() {
            return new Object();
        }

        @Override
        protected void doBegin(Object transaction, TransactionDefinition definition) {
        }

        @Override
        protected void doCommit(DefaultTransactionStatus status) {
            committed++;
        }

        @Override
        protected void doRollback(DefaultTransactionStatus status) {
            rolledBack++;
        }
    }

    protected static class TrackingStorage implements StoragePort {

        protected final Map<String, byte[]> objects = new HashMap<>();
        protected final List<String> deletedKeys = new ArrayList<>();
        protected int storeCalls;
        protected long lastStoredContentLength;
        protected int failOnStoreCall = -1;

        protected void seed(String key, String content) {
            objects.put(key, content.getBytes(StandardCharsets.UTF_8));
        }

        protected String content(String key) {
            return new String(objects.get(key), StandardCharsets.UTF_8);
        }

        @Override
        public void store(String key, InputStream content, long contentLength, String contentType) {
            lastStoredContentLength = contentLength;
            try {
                objects.put(key, content.readAllBytes());
            } catch (IOException exception) {
                throw new StoragePortException("test storage read failed", exception);
            }
            storeCalls++;
            if (storeCalls == failOnStoreCall) {
                throw new StoragePortException("simulated partial store failure");
            }
        }

        @Override
        public InputStream retrieve(String key) {
            byte[] content = objects.get(key);
            if (content == null) {
                throw new StoragePortException("missing test object");
            }
            return new ByteArrayInputStream(content);
        }

        @Override
        public InputStream retrieveRange(String key, long offset, long length) {
            byte[] content = objects.get(key);
            if (content == null) {
                throw new StoragePortException("missing test object");
            }
            return new ByteArrayInputStream(content, Math.toIntExact(offset), Math.toIntExact(length));
        }

        @Override
        public long size(String key) {
            byte[] content = objects.get(key);
            if (content == null) {
                throw new StoragePortException("missing test object");
            }
            return content.length;
        }

        @Override
        public void delete(String key) {
            deletedKeys.add(key);
            objects.remove(key);
        }

        @Override
        public boolean exists(String key) {
            return objects.containsKey(key);
        }
    }
}
