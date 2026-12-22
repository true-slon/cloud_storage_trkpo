package ru.trkpo.cloudstorage.application.download;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.trkpo.cloudstorage.application.port.ClockPort;
import ru.trkpo.cloudstorage.application.storage.FileStorage;
import ru.trkpo.cloudstorage.application.storage.FolderStorage;
import ru.trkpo.cloudstorage.application.storage.SharedLinkStorage;
import ru.trkpo.cloudstorage.application.storage.UserStorage;
import ru.trkpo.cloudstorage.persistence.entity.FileEntity;
import ru.trkpo.cloudstorage.persistence.entity.FolderEntity;
import ru.trkpo.cloudstorage.persistence.entity.SharedLinkEntity;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class SharedLinkService {
    private final SecureRandom random = new SecureRandom();
    private final SharedLinkStorage sharedLinkStorage;
    private final FileStorage fileStorage;
    private final FolderStorage folderStorage;
    private final UserStorage userStorage;
    private final ClockPort clock;
    private final DownloadService downloads;

    public record CreatedLink(UUID id, String path, Instant expiresAt) {}

    @Transactional
    public CreatedLink create(UUID ownerId, UUID id, boolean folder, Instant expiresAt) {
        userStorage.lockOwner(ownerId);
        var now = clock.now();
        if (expiresAt != null && !expiresAt.isAfter(now)) {
            throw new DownloadException(400, "INVALID_EXPIRY", "Укажите дату в будущем");
        }
        FileEntity file = null;
        FolderEntity directory = null;
        if (folder) {
            directory = folderStorage.findOwned(id, ownerId)
                    .filter(item -> !item.isDeleted()).orElseThrow(SharedLinkService::missingObject);
        } else {
            file = fileStorage.findActive(id, ownerId)
                    .orElseThrow(SharedLinkService::missingObject);
        }
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = HexFormat.of().formatHex(bytes);
        var saved = sharedLinkStorage.create(new SharedLinkEntity(userStorage.reference(ownerId), file, directory,
                hash(token), now, expiresAt));
        return new CreatedLink(saved.getId(), "/app/v1/public/share/" + token, expiresAt);
    }

    @Transactional
    public void revoke(UUID ownerId, UUID linkId) {
        if (!sharedLinkStorage.revoke(linkId, ownerId)) {
            throw unavailable();
        }
    }

    @Transactional
    public DownloadService.Download open(String token) {
        String tokenHash = hash(token);
        UUID ownerId = sharedLinkStorage.ownerId(tokenHash).orElseThrow(SharedLinkService::unavailable);
        userStorage.lockOwner(ownerId);
        // A revoke or expiry while waiting for the owner's write must take effect.
        var link = sharedLinkStorage.findByTokenHash(tokenHash)
                .filter(item -> "download".equals(item.getPermissionLevel()) && item.getPasswordHash() == null)
                .filter(item -> item.getExpiresAt() == null || clock.now().isBefore(item.getExpiresAt()))
                .orElseThrow(SharedLinkService::unavailable);
        return link.getFile() != null
                ? downloads.openFileLocked(ownerId, link.getFile().getId())
                : downloads.planArchiveLocked(ownerId, List.of(), List.of(link.getFolder().getId()));
    }

    private static String hash(String token) {
        try {
            var bytes = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(bytes);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static DownloadException missingObject() {
        return new DownloadException(404, "OBJECT_NOT_FOUND", "Объект не найден. Возможно, он был удалён");
    }

    private static DownloadException unavailable() {
        return new DownloadException(404, "SHARE_LINK_NOT_FOUND", "Ссылка не найдена или истекла");
    }
}
