package ru.trkpo.cloudstorage.application.storage;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import ru.trkpo.cloudstorage.application.filesystem.FileItemResponse;
import ru.trkpo.cloudstorage.application.filesystem.FolderItemResponse;
import ru.trkpo.cloudstorage.application.filesystem.FolderListingResponse;

import java.util.UUID;

@Component
@RequiredArgsConstructor
public class FolderListingStorage {

    private final FolderStorage folders;
    private final FileStorage files;
    private final StorageCache cache;
    private final ObjectMapper objectMapper;

    public FolderListingResponse list(UUID userId, UUID parentId) {
        return cache.getOrLoad(cacheKey(userId, parentId),
                () -> load(userId, parentId),
                cached -> {
                    if (parentId != null) {
                        folders.requireVisible(parentId, userId);
                    }
                    return decode(cached);
                },
                this::encode);
    }

    public void invalidate(UUID userId, UUID folderId) {
        cache.evictAfterCommit(cacheKey(userId, folderId));
    }

    public static String cacheKey(UUID userId, UUID parentId) {
        return "folder:list:" + userId + ":" + (parentId == null ? "root" : parentId);
    }

    private FolderListingResponse load(UUID userId, UUID parentId) {
        String path = parentId == null ? "" : folders.requireVisible(parentId, userId).getFullPath();
        var children = folders.children(userId, parentId).stream().map(FolderItemResponse::from).toList();
        var items = files.visibleIn(userId, parentId).stream()
                .map(file -> FileItemResponse.from(file, parentId, path))
                .toList();
        return new FolderListingResponse(children, items, children.size(), items.size());
    }

    private String encode(FolderListingResponse response) {
        try {
            return objectMapper.writeValueAsString(response);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Unable to serialize folder listing", exception);
        }
    }

    private FolderListingResponse decode(String value) {
        try {
            return objectMapper.readValue(value, FolderListingResponse.class);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Invalid folder listing cache entry", exception);
        }
    }
}
