package ru.trkpo.cloudstorage.web.trash;

import java.util.List;
import java.util.UUID;

public record MoveToTrashRequest(List<UUID> fileIds, List<UUID> folderIds) {
}
