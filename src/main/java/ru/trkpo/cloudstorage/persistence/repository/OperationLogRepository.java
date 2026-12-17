package ru.trkpo.cloudstorage.persistence.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.trkpo.cloudstorage.persistence.entity.OperationLogEntity;

import java.util.UUID;

public interface OperationLogRepository extends JpaRepository<OperationLogEntity, UUID> {
}
