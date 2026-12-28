package ru.trkpo.cloudstorage.application.storage;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import ru.trkpo.cloudstorage.persistence.entity.SharedLinkEntity;
import ru.trkpo.cloudstorage.persistence.repository.SharedLinkRepository;

import java.util.Optional;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class SharedLinkStorage {

    private final SharedLinkRepository links;

    public SharedLinkEntity create(SharedLinkEntity link) {
        return links.save(link);
    }

    public boolean revoke(UUID id, UUID ownerId) {
        return links.revoke(id, ownerId) != 0;
    }

    public Optional<UUID> ownerId(String tokenHash) {
        return links.findOwnerIdByTokenHash(tokenHash);
    }

    public Optional<SharedLinkEntity> findByTokenHash(String tokenHash) {
        return links.findByTokenHash(tokenHash);
    }
}
