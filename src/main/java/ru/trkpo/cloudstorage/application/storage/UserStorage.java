package ru.trkpo.cloudstorage.application.storage;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import ru.trkpo.cloudstorage.persistence.entity.UserEntity;
import ru.trkpo.cloudstorage.persistence.repository.UserRepository;

import java.util.Optional;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class UserStorage {

    private final UserRepository users;

    public void lockOwner(UUID ownerId) {
        users.lockOwner(ownerId);
    }

    public UserEntity reference(UUID id) {
        return users.getReferenceById(id);
    }

    public Optional<UserEntity> find(UUID id) {
        return users.findById(id);
    }

    public boolean emailExists(String email) {
        return users.existsByEmailIgnoreCase(email);
    }

    public Optional<UserEntity> findByEmail(String email) {
        return users.findByEmailIgnoreCase(email);
    }

    public void create(UserEntity user) {
        users.saveAndFlush(user);
    }
}
