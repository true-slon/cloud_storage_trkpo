package ru.trkpo.cloudstorage.application.filesystem;

import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.trkpo.cloudstorage.application.audit.OperationContext;
import ru.trkpo.cloudstorage.application.audit.OperationLogService;
import ru.trkpo.cloudstorage.application.port.ClockPort;
import ru.trkpo.cloudstorage.application.port.IdGeneratorPort;
import ru.trkpo.cloudstorage.application.port.StoragePort;
import ru.trkpo.cloudstorage.application.port.StoragePortException;
import ru.trkpo.cloudstorage.application.preview.FileUploadedEvent;
import ru.trkpo.cloudstorage.application.quota.QuotaService;
import ru.trkpo.cloudstorage.application.quota.StorageQuotaExceededException;
import ru.trkpo.cloudstorage.application.storage.FileStorage;
import ru.trkpo.cloudstorage.application.storage.FolderListingStorage;
import ru.trkpo.cloudstorage.application.storage.FolderStorage;
import ru.trkpo.cloudstorage.application.storage.TrashStorage;
import ru.trkpo.cloudstorage.application.storage.UserStorage;
import ru.trkpo.cloudstorage.persistence.entity.FileEntity;
import ru.trkpo.cloudstorage.persistence.entity.FileFolderLinkEntity;
import ru.trkpo.cloudstorage.persistence.entity.FileFolderLinkId;
import ru.trkpo.cloudstorage.persistence.entity.FolderEntity;
import ru.trkpo.cloudstorage.persistence.entity.UserEntity;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ObjectCopyService {

    private final FileStorage fileStorage;
    private final FolderStorage folderStorage;
    private final TrashStorage trashStorage;
    private final UserStorage userStorage;
    private final StoragePort storagePort;
    private final QuotaService quotaService;
    private final FolderListingStorage listings;
    private final IdGeneratorPort idGenerator;
    private final ClockPort clock;
    private final OperationLogService operationLogService;
    private final ApplicationEventPublisher eventPublisher;
    private final CopyNameGenerator copyNameGenerator;
    private final StorageRollbackCleanup rollbackCleanup;

    @Transactional
    public CopyObjectsResponse copy(CopyObjectsCommand command) {
        userStorage.lockOwner(command.userId());
        FolderEntity destination = command.targetFolderId() == null
                ? null
                : requireOwnedFolder(
                        command.targetFolderId(),
                        command.userId(),
                        ObjectCopyError.TARGET_FOLDER_NOT_FOUND
                );
        Set<UUID> trashedFolderIds = new HashSet<>(trashStorage.folderIds(command.userId()));
        if (destination != null && (destination.isDeleted() || trashedFolderIds.contains(destination.getId()))) {
            throw new ObjectCopyException(ObjectCopyError.TARGET_FOLDER_NOT_FOUND);
        }
        Set<UUID> trashedFileIds = new HashSet<>(
                trashStorage.fileIds(command.userId())
        );

        List<ObjectCopySnapshot> snapshots = command.objects().stream()
                .map(object -> snapshotObject(command.userId(), object, destination, trashedFolderIds, trashedFileIds))
                .toList();
        long totalSize = snapshots.stream()
                .mapToLong(ObjectCopySnapshot::sizeBytes)
                .reduce(0L, ObjectCopyService::addBytes);

        try {
            quotaService.addUsedBytes(command.userId(), totalSize);
        } catch (StorageQuotaExceededException exception) {
            throw new ObjectCopyException(ObjectCopyError.STORAGE_QUOTA_EXCEEDED, exception);
        }

        Set<UUID> affectedFolderIds = new HashSet<>();
        affectedFolderIds.add(destination == null ? null : destination.getId());
        List<CopyItemResult> results = new ArrayList<>(snapshots.size());
        UserEntity owner = userStorage.reference(command.userId());
        for (ObjectCopySnapshot snapshot : snapshots) {
            UUID copyId;
            if (snapshot instanceof FileCopySnapshot file) {
                copyId = copyFile(file, destination, owner, command.userId());
            } else if (snapshot instanceof FolderCopySnapshot folder) {
                copyId = copyFolder(folder, destination, owner, command.userId(), affectedFolderIds);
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
        affectedFolderIds.forEach(folderId -> listings.invalidate(command.userId(), folderId));
        return new CopyObjectsResponse(results);
    }

    private ObjectCopySnapshot snapshotObject(
            UUID userId,
            ObjectReference object,
            FolderEntity destination,
            Set<UUID> trashedFolderIds,
            Set<UUID> trashedFileIds
    ) {
        return switch (object.type()) {
            case FILE -> snapshotFile(userId, object.id(), trashedFileIds);
            case FOLDER -> snapshotFolder(userId, object.id(), destination, trashedFolderIds, trashedFileIds);
        };
    }

    private FileCopySnapshot snapshotFile(UUID userId, UUID fileId, Set<UUID> trashedFileIds) {
        FileEntity file = fileStorage.lockOwned(fileId, userId)
                .orElseThrow(() -> fileStorage.exists(fileId)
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
            Set<UUID> trashedFolderIds,
            Set<UUID> trashedFileIds
    ) {
        FolderEntity folder = requireOwnedFolder(folderId, userId, ObjectCopyError.OBJECT_NOT_FOUND);
        String sourcePath = folder.getFullPath();
        if (folder.isDeleted() || trashedFolderIds.contains(folderId)) {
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
        folderStorage.descendants(userId, sourcePath + "/").stream()
                .filter(child -> !child.isDeleted() && !trashedFolderIds.contains(child.getId()))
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
            List<FileEntity> files = fileStorage.visibleIn(userId, active.getId());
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
            Set<UUID> affectedFolderIds
    ) {
        String name = copyNameGenerator.uniqueFolderName(
                snapshot.name(),
                candidate -> folderStorage.nameTaken(userId, parent == null ? null : parent.getId(), candidate)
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
        folderStorage.save(copy);
        affectedFolderIds.add(folderId);

        for (FileCopySnapshot file : snapshot.files()) {
            copyFile(file, copy, owner, userId);
        }
        for (FolderCopySnapshot child : snapshot.children()) {
            copyFolder(child, copy, owner, userId, affectedFolderIds);
        }
        return folderId;
    }

    private UUID copyFile(
            FileCopySnapshot snapshot,
            FolderEntity parent,
            UserEntity owner,
            UUID userId
    ) {
        String name = copyNameGenerator.uniqueFileName(
                snapshot.name(),
                candidate -> folderStorage.nameTaken(userId, parent == null ? null : parent.getId(), candidate)
        );
        UUID fileId = idGenerator.nextId();
        String storageKey = "files/" + fileId;
        try (InputStream content = storagePort.retrieve(snapshot.storageObjectKey())) {
            rollbackCleanup.trackNewObject(storageKey);
            storagePort.store(storageKey, content, snapshot.sizeBytes(), snapshot.mimeType());
        } catch (StoragePortException | IOException exception) {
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
        fileStorage.save(copy);
        if (parent != null) {
            fileStorage.link(new FileFolderLinkEntity(
                    new FileFolderLinkId(fileId, parent.getId()),
                    copy,
                    parent,
                    now
            ));
        }
        eventPublisher.publishEvent(new FileUploadedEvent(fileId));
        return fileId;
    }

    private FolderEntity requireOwnedFolder(UUID folderId, UUID userId, ObjectCopyError missingError) {
        return folderStorage.findOwned(folderId, userId)
                .orElseThrow(() -> folderStorage.exists(folderId)
                        ? new ObjectCopyException(ObjectCopyError.ACCESS_DENIED)
                        : new ObjectCopyException(missingError));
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
