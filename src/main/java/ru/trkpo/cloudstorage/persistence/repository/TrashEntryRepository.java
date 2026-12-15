package ru.trkpo.cloudstorage.persistence.repository;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import ru.trkpo.cloudstorage.persistence.entity.TrashEntryEntity;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TrashEntryRepository extends JpaRepository<TrashEntryEntity, UUID> {

    @EntityGraph(attributePaths = {"file", "folder"})
    List<TrashEntryEntity> findByOwner_IdOrderByDeletedAtDesc(UUID ownerId);

    @EntityGraph(attributePaths = {"file", "folder"})
    Optional<TrashEntryEntity> findByIdAndOwner_Id(UUID id, UUID ownerId);

    List<TrashEntryEntity> findByFolder_IdIn(Collection<UUID> folderIds);

    List<TrashEntryEntity> findByFile_IdIn(Collection<UUID> fileIds);

    boolean existsByFolder_Id(UUID folderId);

    boolean existsByFile_Id(UUID fileId);
}
