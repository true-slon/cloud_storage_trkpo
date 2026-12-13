package ru.trkpo.cloudstorage.persistence.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.trkpo.cloudstorage.persistence.entity.FileFolderLinkEntity;
import ru.trkpo.cloudstorage.persistence.entity.FileFolderLinkId;

public interface FileFolderLinkRepository extends JpaRepository<FileFolderLinkEntity, FileFolderLinkId> {
}
