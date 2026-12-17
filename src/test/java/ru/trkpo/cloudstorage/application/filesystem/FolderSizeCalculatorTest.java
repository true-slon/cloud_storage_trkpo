package ru.trkpo.cloudstorage.application.filesystem;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FolderSizeCalculatorTest {

    private static UUID id(int value) {
        return UUID.nameUUIDFromBytes(("node-" + value).getBytes());
    }

    @Test
    void emptyFolderHasZeroSize() {
        UUID root = id(1);
        assertEquals(0L, FolderSizeCalculator.totalSize(
                root,
                List.of(new FolderSizeCalculator.Node(root, null, false)),
                Map.of()
        ));
    }

    @Test
    void sumsFilesInRootFolder() {
        UUID root = id(1);
        assertEquals(300L, FolderSizeCalculator.totalSize(
                root,
                List.of(new FolderSizeCalculator.Node(root, null, false)),
                Map.of(root, 300L)
        ));
    }

    @Test
    void sumsNestedFoldersAtAnyDepth() {
        UUID root = id(1);
        UUID child = id(2);
        UUID grandchild = id(3);
        assertEquals(1_000_000_000_023L, FolderSizeCalculator.totalSize(
                root,
                List.of(
                        new FolderSizeCalculator.Node(root, null, false),
                        new FolderSizeCalculator.Node(child, root, false),
                        new FolderSizeCalculator.Node(grandchild, child, false)
                ),
                Map.of(root, 3L, child, 20L, grandchild, 1_000_000_000_000L)
        ));
    }

    @Test
    void excludesTrashedSubtree() {
        UUID root = id(1);
        UUID trashed = id(2);
        UUID nested = id(3);
        UUID sibling = id(4);
        assertEquals(11L, FolderSizeCalculator.totalSize(
                root,
                List.of(
                        new FolderSizeCalculator.Node(root, null, false),
                        new FolderSizeCalculator.Node(trashed, root, true),
                        new FolderSizeCalculator.Node(nested, trashed, false),
                        new FolderSizeCalculator.Node(sibling, root, false)
                ),
                Map.of(root, 10L, trashed, 100L, nested, 1000L, sibling, 1L)
        ));
    }

    @Test
    void ignoresSiblingsAndUnrelatedFolders() {
        UUID root = id(1);
        UUID target = id(5);
        UUID child = id(6);
        UUID sibling = id(2);
        assertEquals(15L, FolderSizeCalculator.totalSize(
                target,
                List.of(
                        new FolderSizeCalculator.Node(root, null, false),
                        new FolderSizeCalculator.Node(sibling, root, false),
                        new FolderSizeCalculator.Node(target, root, false),
                        new FolderSizeCalculator.Node(child, target, false)
                ),
                Map.of(root, 100L, sibling, 200L, target, 7L, child, 8L)
        ));
    }

    @Test
    void handlesCyclesWithoutDoubleCounting() {
        UUID first = id(1);
        UUID second = id(2);
        assertEquals(30L, FolderSizeCalculator.totalSize(
                first,
                List.of(
                        new FolderSizeCalculator.Node(first, second, false),
                        new FolderSizeCalculator.Node(second, first, false)
                ),
                Map.of(first, 10L, second, 20L)
        ));
    }
}
