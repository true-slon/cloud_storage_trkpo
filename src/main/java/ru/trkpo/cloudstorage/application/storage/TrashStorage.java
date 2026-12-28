package ru.trkpo.cloudstorage.application.storage;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import ru.trkpo.cloudstorage.persistence.entity.TrashEntryEntity;
import ru.trkpo.cloudstorage.persistence.repository.TrashEntryRepository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class TrashStorage {

    private final TrashEntryRepository entries;

    public List<TrashEntryEntity> list(UUID ownerId) {
        return entries.findByOwner_IdOrderByDeletedAtDesc(ownerId);
    }

    public List<TrashEntryEntity> expiredAt(Instant now) {
        return entries.findByAutoDeleteAtLessThanEqualOrderByAutoDeleteAtAsc(now);
    }

    public List<UUID> folderIds(UUID ownerId) {
        return entries.findTrashedFolderIdsByOwnerId(ownerId);
    }

    public List<UUID> fileIds(UUID ownerId) {
        return entries.findTrashedFileIdsByOwnerId(ownerId);
    }

    public List<TrashEntryEntity> forFolders(Collection<UUID> folderIds) {
        return entries.findByFolder_IdIn(folderIds);
    }

    public List<TrashEntryEntity> forFiles(Collection<UUID> fileIds) {
        return entries.findByFile_IdIn(fileIds);
    }

    public Optional<TrashEntryEntity> lock(UUID entryId, UUID ownerId) {
        return entries.lockByIdAndOwnerId(entryId, ownerId);
    }

    public List<TrashEntryEntity> lockEntries(Collection<UUID> entryIds, UUID ownerId) {
        return entries.lockByIdInAndOwnerId(entryIds, ownerId);
    }

    public List<TrashEntryEntity> lockAll(UUID ownerId) {
        return entries.lockAllByOwnerId(ownerId);
    }

    public void addAll(Collection<TrashEntryEntity> items) {
        entries.saveAll(items);
    }

    public void remove(TrashEntryEntity entry) {
        entries.delete(entry);
    }
}
