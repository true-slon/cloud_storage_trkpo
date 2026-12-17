package ru.trkpo.cloudstorage.application.filesystem;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class FolderSizeCalculator {

    private FolderSizeCalculator() {
    }

    public record Node(UUID id, UUID parentId, boolean trashed) {
    }

    public static long totalSize(
            UUID rootId,
            Collection<Node> nodes,
            Map<UUID, Long> fileBytesByFolder
    ) {
        Map<UUID, List<Node>> children = new HashMap<>();
        for (Node node : nodes) {
            if (node.parentId() != null) {
                children.computeIfAbsent(node.parentId(), key -> new ArrayList<>()).add(node);
            }
        }

        long total = 0;
        Set<UUID> visited = new HashSet<>();
        Deque<UUID> stack = new ArrayDeque<>();
        stack.push(rootId);
        while (!stack.isEmpty()) {
            UUID id = stack.pop();
            if (!visited.add(id)) {
                continue;
            }
            total += fileBytesByFolder.getOrDefault(id, 0L);
            for (Node child : children.getOrDefault(id, List.of())) {
                if (!child.trashed()) {
                    stack.push(child.id());
                }
            }
        }
        return total;
    }
}
