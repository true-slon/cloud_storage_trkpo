package ru.trkpo.cloudstorage.application.filesystem;

import java.util.List;

public record MoveObjectsResponse(List<MoveItemResult> results) {
}
