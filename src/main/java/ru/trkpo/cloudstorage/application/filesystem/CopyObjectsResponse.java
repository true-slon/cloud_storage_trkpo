package ru.trkpo.cloudstorage.application.filesystem;

import java.util.List;

public record CopyObjectsResponse(List<CopyItemResult> results) {
}
