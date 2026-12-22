package ru.trkpo.cloudstorage.application.download;

import org.junit.jupiter.api.Test;
import ru.trkpo.cloudstorage.application.port.StoragePort;
import ru.trkpo.cloudstorage.application.storage.FileStorage;
import ru.trkpo.cloudstorage.application.storage.FolderStorage;
import ru.trkpo.cloudstorage.application.storage.UserStorage;
import ru.trkpo.cloudstorage.persistence.entity.FileEntity;
import ru.trkpo.cloudstorage.persistence.entity.FolderEntity;
import ru.trkpo.cloudstorage.persistence.repository.FileFolderLinkRepository;
import ru.trkpo.cloudstorage.persistence.repository.FileRepository;
import ru.trkpo.cloudstorage.persistence.repository.FolderRepository;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.zip.ZipInputStream;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class DownloadServiceTest {
    private final UUID owner = UUID.randomUUID();
    private final FileRepository files = mock(FileRepository.class);
    private final FolderRepository folders = mock(FolderRepository.class);
    private final StoragePort storage = mock(StoragePort.class);
    private final ArchiveReads reads = new ArchiveReads();
    private final DownloadService downloads = new DownloadService(
            new FileStorage(files, mock(FileFolderLinkRepository.class)),
            new FolderStorage(folders, files),
            storage, mock(UserStorage.class), reads
    );

    @Test
    void includesNestedBytesAndAcceptsExactlyFourGiB() {
        var root = new FolderEntity(UUID.randomUUID(), null, null, "dir", "/dir", 0, Instant.EPOCH, Instant.EPOCH);
        when(folders.findByIdAndOwner_Id(root.getId(), owner)).thenReturn(Optional.of(root));
        var direct = file("direct", 1);
        var fits = file("nested", (1L << 32) - 1);
        var exceeds = file("nested", 1L << 32);
        when(files.findActiveInFolder(owner, root.getId())).thenReturn(List.of(fits)).thenReturn(List.of(exceeds));
        var ids = List.of(direct.getId());
        var dirs = List.of(root.getId());
        try (var plan = downloads.planArchive(owner, ids, dirs)) {
            assertThat(plan.entries()).hasSize(3);
            assertThat(reads.contains("nested")).isTrue();
        }
        assertThat(reads.contains("nested")).isFalse();
        assertThatThrownBy(() -> downloads.planArchive(owner, ids, dirs))
                .isInstanceOf(DownloadException.class).hasMessageContaining("частями не более 4 ГБ");
        verifyNoInteractions(storage);
    }

    @Test
    void missingSelectionFailsBeforeOpeningStorage() {
        var missing = UUID.randomUUID();
        assertThatThrownBy(() -> downloads.openFile(owner, missing))
                .hasMessage("Объект не найден. Возможно, он был удалён");
        assertThatThrownBy(() -> downloads.planArchive(owner, List.of(missing, file("ok", 1).getId()), List.of()))
                .hasMessage("Часть выбранных объектов удалена. Обновите список и повторите скачивание");
        assertThat(reads.contains("ok")).isFalse();
        verifyNoInteractions(storage);
    }

    @Test
    void keepsSnapshotUntilLastConcurrentReaderCloses() throws Exception {
        var file = file("old", 2);
        var ids = List.of(file.getId());
        when(storage.retrieve("old")).thenReturn(new ByteArrayInputStream(new byte[]{1, 2}));
        try (var first = downloads.planArchive(owner, ids, List.of())) {
            try (var second = downloads.planArchive(owner, ids, List.of())) {
                assertThat(second.entries()).isEqualTo(first.entries());
            }
            assertThat(reads.contains("old")).isTrue();
            file.rename("new.txt", Instant.now());
            file.replaceContent("text/plain", 5, "new", Instant.now());
            var target = new ByteArrayOutputStream();
            downloads.writeArchive(first.entries(), target);
            try (var zip = new ZipInputStream(new ByteArrayInputStream(target.toByteArray()))) {
                assertThat(zip.getNextEntry().getName()).isEqualTo("old.txt");
                assertThat(zip.readAllBytes()).containsExactly(1, 2);
            }
        }
        assertThat(reads.contains("old")).isFalse();
    }

    private FileEntity file(String key, long bytes) {
        var id = UUID.randomUUID();
        var file = new FileEntity(id, null, key + ".txt", "text/plain", bytes, null, key, false,
                Instant.EPOCH, Instant.EPOCH);
        when(files.findByIdAndOwner_IdAndDeletedFalse(id, owner)).thenReturn(Optional.of(file));
        return file;
    }
}
