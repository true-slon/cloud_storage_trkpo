package ru.trkpo.cloudstorage.persistence.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.trkpo.cloudstorage.persistence.entity.TrashEntryEntity;

import java.util.UUID;

public interface TrashEntryRepository extends JpaRepository<TrashEntryEntity, UUID> {
}
