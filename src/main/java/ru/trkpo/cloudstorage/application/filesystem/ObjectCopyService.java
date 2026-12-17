package ru.trkpo.cloudstorage.application.filesystem;

import ru.trkpo.cloudstorage.application.preview.FileUploadedEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import ru.trkpo.cloudstorage.application.audit.OperationContext;
import ru.trkpo.cloudstorage.application.audit.OperationLogService;
import ru.trkpo.cloudstorage.application.cache.CacheInvalidator;
import ru.trkpo.cloudstorage.application.port.ClockPort;
import ru.trkpo.cloudstorage.application.port.IdGeneratorPort;
import ru.trkpo.cloudstorage.application.port.StoragePort;
import ru.trkpo.cloudstorage.application.port.StoragePortException;
import ru.trkpo.cloudstorage.application.quota.QuotaService;
import ru.trkpo.cloudstorage.application.quota.StorageQuotaExceededException;
import ru.trkpo.cloudstorage.persistence.entity.FileEntity;
import ru.trkpo.cloudstorage.persistence.entity.FileFolderLinkEntity;
import ru.trkpo.cloudstorage.persistence.entity.FileFolderLinkId;
import ru.trkpo.cloudstorage.persistence.entity.FolderEntity;
import ru.trkpo.cloudstorage.persistence.entity.UserEntity;
import ru.trkpo.cloudstorage.persistence.repository.FileFolderLinkRepository;
import ru.trkpo.cloudstorage.persistence.repository.FileRepository;
import ru.trkpo.cloudstorage.persistence.repository.FolderRepository;
import ru.trkpo.cloudstorage.persistence.repository.TrashEntryRepository;
import ru.trkpo.cloudstorage.persistence.repository.UserRepository;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class ObjectCopyService {

    private static final Logger LOGGER = LoggerFactory.getLogger(ObjectCopyService.class);

    private final FileRepository fileRepository;
    private final FileFolderLinkRepository fileFolderLinkRepository;
    private final FolderRepository folderRepository;
    private final TrashEntryRepository trashEntryRepository;
    private final UserRepository userRepository;
    private final StoragePort storagePort;
    private final QuotaService quotaService;
    private final CacheInvalidator cacheInvalidator;
    private final IdGeneratorPort idGenerator;
    private final ClockPort clock;
    private final OperationLogService operationLogService;
    private final ApplicationEventPublisher eventPublisher;
    private final CopyNameGenerator copyNameGenerator;

    public ObjectCopyService(
            FileRepository fileRepository,
            FileFolderLinkRepository fileFolderLinkRepository,
            FolderRepository folderRepository,
            TrashEntryRepository trashEntryRepository,
            UserRepository userRepository,
            StoragePort storagePort,
            QuotaService quotaService,
            CacheInvalidator cacheInvalidator,
            IdGeneratorPort idGenerator,
            ClockPort clock,
            OperationLogService operationLogService,
            ApplicationEventPublisher eventPublisher,
            CopyNameGenerator copyNameGenerator
    ) {
        this.fileRepository = fileRepository;
        this.fileFolderLinkRepository = fileFolderLinkRepository;
        this.folderRepository = folderRepository;
        this.trashEntryRepository = trashEntryRepository;
        this.userRepository = userRepository;
        this.storagePort = storagePort;
        this.quotaService = quotaService;
        this.cacheInvalidator = cacheInvalidator;
        this.idGenerator = idGenerator;
        this.clock = clock;
        this.operationLogService = operationLogService;
        this.eventPublisher = eventPublisher;
        this.copyNameGenerator = copyNameGenerator;
    }

    @Transactional
    public CopyObjectsResponse copy(CopyObjectsCommand command) {
        userRepository.lockOwner(command.userId());
        FolderEntity destination = command.targetFolderId() == null
                ? null
                : requireOwnedFolder(
                        command.targetFolderId(),
                        command.userId(),
                        ObjectCopyError.TARGET_FOLDER_NOT_FOUND
                );
        List<String> trashedFolderPaths = trashEntryRepository.findTrashedFolderPathsByOwnerId(command.userId());
        if (destination != null && isInTrashedSubtree(destination.getFullPath(), trashedFolderPaths)) {
            throw new ObjectCopyException(ObjectCopyError.TARGET_FOLDER_NOT_FOUND);
        }
        Set<UUID> trashedFileIds = new HashSet<>(
                trashEntryRepository.findTrashedFileIdsByOwnerId(command.userId())
        );

        List<ObjectCopySnapshot> snapshots = command.objects().stream()
                .map(object -> snapshotObject(command.userId(), object, destination, trashedFolderPaths, trashedFileIds))
                .toList();
        long totalSize = snapshots.stream()
                .mapToLong(ObjectCopySnapshot::sizeBytes)
                .reduce(0L, ObjectCopyService::addBytes);

        Set<String> storedKeys = new LinkedHashSet<>();
        registerRollbackCleanup(storedKeys);
        try {
            quotaService.addUsedBytes(command.userId(), totalSize);
        } catch (StorageQuotaExceededException exception) {
            throw new ObjectCopyException(ObjectCopyError.STORAGE_QUOTA_EXCEEDED, exception);
        }

        Set<UUID> affectedFolderIds = new HashSet<>();
        affectedFolderIds.add(destination == null ? null : destination.getId());
        List<CopyItemResult> results = new ArrayList<>(snapshots.size());
        try {
            UserEntity owner = userRepository.getReferenceById(command.userId());
            for (ObjectCopySnapshot snapshot : snapshots) {
                UUID copyId;
                if (snapshot instanceof FileCopySnapshot file) {
                    copyId = copyFile(file, destination, owner, command.userId(), storedKeys);
                } else if (snapshot instanceof FolderCopySnapshot folder) {
                    copyId = copyFolder(folder, destination, owner, command.userId(), storedKeys, affectedFolderIds);
                } else {
                    throw new IllegalStateException("Unsupported copy snapshot type");
                }
                results.add(new CopyItemResult(snapshot.type(), snapshot.sourceId(), copyId));
                operationLogService.recordSuccess(new OperationContext(
                        command.userId(),
                        "OBJECT_COPY",
                        snapshot.type().name(),
                        copyId,
                        command.ipAddress()
                ));
            }
            affectedFolderIds.forEach(folderId -> cacheInvalidator.evictAfterCommit(
                    FolderService.cacheKey(command.userId(), folderId)
            ));
            return new CopyObjectsResponse(results);
        } catch (RuntimeException exception) {
            cleanupStoredObjects(storedKeys, exception);
            throw exception;
        }
    }

    private ObjectCopySnapshot snapshotObject(
            UUID userId,
            ObjectReference object,
            FolderEntity destination,
            List<String> trashedFolderPaths,
            Set<UUID> trashedFileIds
    ) {
        return switch (object.type()) {
            case FILE -> snapshotFile(userId, object.id(), trashedFileIds);
            case FOLDER -> snapshotFolder(userId, object.id(), destination, trashedFolderPaths, trashedFileIds);
        };
    }

    private FileCopySnapshot snapshotFile(UUID userId, UUID fileId, Set<UUID> trashedFileIds) {
        FileEntity file = fileRepository.findByIdAndOwner_Id(fileId, userId)
                .orElseThrow(() -> fileRepository.existsById(fileId)
                        ? new ObjectCopyException(ObjectCopyError.ACCESS_DENIED)
                        : new ObjectCopyException(ObjectCopyError.OBJECT_NOT_FOUND));
        if (file.isDeleted() || trashedFileIds.contains(fileId)) {
            throw new ObjectCopyException(ObjectCopyError.OBJECT_NOT_FOUND);
        }
        return fileSnapshot(file);
    }

    private FolderCopySnapshot snapshotFolder(
            UUID userId,
            UUID folderId,
            FolderEntity destination,
            List<String> trashedFolderPaths,
            Set<UUID> trashedFileIds
    ) {
        FolderEntity folder = requireOwnedFolder(folderId, userId, ObjectCopyError.OBJECT_NOT_FOUND);
        String sourcePath = folder.getFullPath();
        if (isInTrashedSubtree(sourcePath, trashedFolderPaths)) {
            throw new ObjectCopyException(ObjectCopyError.OBJECT_NOT_FOUND);
        }

        if (destination != null) {
            String destinationPath = destination.getFullPath();
            if (destinationPath.equals(sourcePath) || destinationPath.startsWith(sourcePath + "/")) {
                throw new ObjectCopyException(ObjectCopyError.CANNOT_MOVE_TO_SELF_OR_DESCENDANT);
            }
        }

        List<FolderEntity> activeFolders = new ArrayList<>();
        activeFolders.add(folder);
        folderRepository.findByOwner_IdAndFullPathStartingWith(userId, sourcePath + "/").stream()
                .filter(child -> !isInTrashedSubtree(child.getFullPath(), trashedFolderPaths))
                .forEach(activeFolders::add);

        Map<UUID, FolderBuilder> builders = new HashMap<>();
        activeFolders.forEach(active -> builders.put(active.getId(), new FolderBuilder(active)));
        for (FolderBuilder builder : builders.values()) {
            if (builder.source.getId().equals(folderId)) {
                continue;
            }
            FolderEntity parent = builder.source.getParent();
            FolderBuilder parentBuilder = parent == null ? null : builders.get(parent.getId());
            if (parentBuilder != null) {
                parentBuilder.children.add(builder);
            }
        }

        for (FolderEntity active : activeFolders) {
            List<FileEntity> files = fileRepository.findVisibleInFolder(userId, active.getId());
            for (FileEntity file : files) {
                if (!trashedFileIds.contains(file.getId())) {
                    builders.get(active.getId()).files.add(fileSnapshot(file));
                }
            }
        }
        return builders.get(folderId).snapshot();
    }

    private UUID copyFolder(
            FolderCopySnapshot snapshot,
            FolderEntity parent,
            UserEntity owner,
            UUID userId,
            Set<String> storedKeys,
            Set<UUID> affectedFolderIds
    ) {
        String name = copyNameGenerator.uniqueFolderName(
                snapshot.name(),
                candidate -> hasNameConflict(userId, parent == null ? null : parent.getId(), candidate)
        );
        UUID folderId = idGenerator.nextId();
        Instant now = clock.now();
        String fullPath = parent == null ? "/" + name : parent.getFullPath() + "/" + name;
        FolderEntity copy = new FolderEntity(
                folderId,
                owner,
                parent,
                name,
                fullPath,
                snapshot.sizeBytes(),
                now,
                now
        );
        folderRepository.saveAndFlush(copy);
        affectedFolderIds.add(folderId);

        for (FileCopySnapshot file : snapshot.files()) {
            copyFile(file, copy, owner, userId, storedKeys);
        }
        for (FolderCopySnapshot child : snapshot.children()) {
            copyFolder(child, copy, owner, userId, storedKeys, affectedFolderIds);
        }
        return folderId;
    }

    private UUID copyFile(
            FileCopySnapshot snapshot,
            FolderEntity parent,
            UserEntity owner,
            UUID userId,
            Set<String> storedKeys
    ) {
        String name = copyNameGenerator.uniqueFileName(
                snapshot.name(),
                candidate -> hasNameConflict(userId, parent == null ? null : parent.getId(), candidate)
        );
        UUID fileId = idGenerator.nextId();
        String storageKey = "files/" + fileId;
        storedKeys.add(storageKey);
        try (InputStream content = storagePort.retrieve(snapshot.storageObjectKey())) {
            storagePort.store(storageKey, content, snapshot.sizeBytes(), snapshot.mimeType());
        } catch (StoragePortException exception) {
            throw new ObjectCopyException(ObjectCopyError.STORAGE_UNAVAILABLE, exception);
        } catch (IOException exception) {
            throw new ObjectCopyException(ObjectCopyError.STORAGE_UNAVAILABLE, exception);
        }

        Instant now = clock.now();
        FileEntity copy = new FileEntity(
                fileId,
                owner,
                name,
                snapshot.mimeType(),
                snapshot.sizeBytes(),
                snapshot.checksumSha256(),
                storageKey,
                false,
                now,
                now
        );
        fileRepository.saveAndFlush(copy);
        if (parent != null) {
            fileFolderLinkRepository.saveAndFlush(new FileFolderLinkEntity(
                    new FileFolderLinkId(fileId, parent.getId()),
                    copy,
                    parent,
                    now
            ));
        }
        eventPublisher.publishEvent(new FileUploadedEvent(fileId));
        return fileId;
    }

    private boolean hasNameConflict(UUID userId, UUID parentId, String name) {
        return folderRepository.existsSiblingNamed(userId, parentId, name)
                || (parentId == null
                ? fileRepository.existsAtRootWithName(userId, name)
                : fileRepository.existsInFolderWithName(userId, parentId, name));
    }

    private FolderEntity requireOwnedFolder(UUID folderId, UUID userId, ObjectCopyError missingError) {
        return folderRepository.findByIdAndOwner_Id(folderId, userId)
                .orElseThrow(() -> folderRepository.existsById(folderId)
                        ? new ObjectCopyException(ObjectCopyError.ACCESS_DENIED)
                        : new ObjectCopyException(missingError));
    }

    private void registerRollbackCleanup(Set<String> storedKeys) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new IllegalStateException("Object copy requires an active transaction");
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != STATUS_COMMITTED) {
                    try {
                        cleanupStoredObjects(storedKeys, null);
                    } catch (RuntimeException exception) {
                        LOGGER.error("Could not clean up copied storage objects after rollback", exception);
                    }
                }
            }
        });
    }

    private void cleanupStoredObjects(Set<String> storedKeys, RuntimeException originalFailure) {
        RuntimeException cleanupFailure = null;
        for (String key : List.copyOf(storedKeys)) {
            try {
                storagePort.delete(key);
                storedKeys.remove(key);
            } catch (RuntimeException exception) {
                if (originalFailure != null) {
                    originalFailure.addSuppressed(exception);
                } else if (cleanupFailure == null) {
                    cleanupFailure = exception;
                } else {
                    cleanupFailure.addSuppressed(exception);
                }
            }
        }
        if (cleanupFailure != null) {
            throw cleanupFailure;
        }
    }

    private static boolean isInTrashedSubtree(String path, List<String> trashedFolderPaths) {
        return trashedFolderPaths.stream()
                .anyMatch(trashedPath -> path.equals(trashedPath) || path.startsWith(trashedPath + "/"));
    }

    private static FileCopySnapshot fileSnapshot(FileEntity file) {
        return new FileCopySnapshot(
                file.getId(),
                file.getName(),
                file.getMimeType(),
                file.getSizeBytes(),
                file.getChecksumSha256(),
                file.getStorageObjectKey()
        );
    }

    private static long addBytes(long current, long additional) {
        try {
            return Math.addExact(current, additional);
        } catch (ArithmeticException exception) {
            throw new ObjectCopyException(ObjectCopyError.STORAGE_QUOTA_EXCEEDED, exception);
        }
    }

    private sealed interface ObjectCopySnapshot permits FileCopySnapshot, FolderCopySnapshot {
        UUID sourceId();

        MoveObjectType type();

        long sizeBytes();
    }

    private record FileCopySnapshot(
            UUID sourceId,
            String name,
            String mimeType,
            long sizeBytes,
            String checksumSha256,
            String storageObjectKey
    ) implements ObjectCopySnapshot {
        @Override
        public MoveObjectType type() {
            return MoveObjectType.FILE;
        }
    }

    private record FolderCopySnapshot(
            UUID sourceId,
            String name,
            List<FileCopySnapshot> files,
            List<FolderCopySnapshot> children,
            long sizeBytes
    ) implements ObjectCopySnapshot {
        @Override
        public MoveObjectType type() {
            return MoveObjectType.FOLDER;
        }
    }

    private static final class FolderBuilder {
        private final FolderEntity source;
        private final List<FileCopySnapshot> files = new ArrayList<>();
        private final List<FolderBuilder> children = new ArrayList<>();

        private FolderBuilder(FolderEntity source) {
            this.source = source;
        }

        private FolderCopySnapshot snapshot() {
            List<FolderCopySnapshot> childSnapshots = children.stream()
                    .sorted(Comparator.comparing(child -> child.source.getName()))
                    .map(FolderBuilder::snapshot)
                    .toList();
            List<FileCopySnapshot> fileSnapshots = files.stream()
                    .sorted(Comparator.comparing(FileCopySnapshot::name))
                    .toList();
            long size = fileSnapshots.stream()
                    .mapToLong(FileCopySnapshot::sizeBytes)
                    .reduce(0L, ObjectCopyService::addBytes);
            size = childSnapshots.stream()
                    .mapToLong(FolderCopySnapshot::sizeBytes)
                    .reduce(size, ObjectCopyService::addBytes);
            return new FolderCopySnapshot(
                    source.getId(),
                    source.getName(),
                    fileSnapshots,
                    childSnapshots,
                    size
            );
        }
    }
}
