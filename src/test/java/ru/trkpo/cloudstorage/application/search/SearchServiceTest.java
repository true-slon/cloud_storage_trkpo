package ru.trkpo.cloudstorage.application.search;

import org.junit.jupiter.api.Test;
import ru.trkpo.cloudstorage.application.filesystem.FileCategory;
import ru.trkpo.cloudstorage.application.filesystem.FolderException;
import ru.trkpo.cloudstorage.application.storage.FileStorage;
import ru.trkpo.cloudstorage.application.storage.FolderStorage;
import ru.trkpo.cloudstorage.persistence.entity.FileEntity;
import ru.trkpo.cloudstorage.persistence.entity.FileFolderLinkEntity;
import ru.trkpo.cloudstorage.persistence.entity.FolderEntity;
import ru.trkpo.cloudstorage.persistence.repository.FileFolderLinkRepository;
import ru.trkpo.cloudstorage.persistence.repository.FileRepository;
import ru.trkpo.cloudstorage.persistence.repository.FolderRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SearchServiceTest {
    private final FolderRepository folders = mock(FolderRepository.class);
    private final FileRepository files = mock(FileRepository.class);
    private final FileFolderLinkRepository links = mock(FileFolderLinkRepository.class);
    private final SearchService search = new SearchService(new FolderStorage(folders, files), new FileStorage(files, links));
    private final UUID userId = UUID.randomUUID();

    @Test
    void scopedSearchUsesTheLinkInsideTheSelectedTree() {
        var scope = folder("/A");
        var sibling = folder("/AB");
        var child = folder("/A/B");
        var file = mock(FileEntity.class);
        var fileId = UUID.randomUUID();
        when(file.getId()).thenReturn(fileId);
        when(file.getName()).thenReturn("report.pdf");
        when(file.getMimeType()).thenReturn("application/pdf");
        when(folders.findByIdAndOwner_Id(scope.getId(), userId)).thenReturn(Optional.of(scope));
        when(files.findByOwner_IdAndDeletedFalseAndNameContainingIgnoreCaseOrderByNameAsc(userId, "report"))
                .thenReturn(List.of(file));
        var fileLinks = List.of(link(file, sibling), link(file, child));
        when(links.findByFile_IdIn(List.of(fileId))).thenReturn(fileLinks);

        assertThat(search.search(userId, "report", FileCategory.DOCUMENT, scope.getId()))
                .singleElement().satisfies(result -> {
                    assertThat(result.parentFolderId()).isEqualTo(child.getId());
                    assertThat(result.fullPath()).isEqualTo("/A/B/report.pdf");
                });
    }

    @Test
    void rejectsDeletedSearchScope() {
        var scope = folder("/A");
        when(scope.isDeleted()).thenReturn(true);
        when(folders.findByIdAndOwner_Id(scope.getId(), userId)).thenReturn(Optional.of(scope));

        assertThatThrownBy(() -> search.search(userId, "report", null, scope.getId()))
                .isInstanceOf(FolderException.class);
    }

    private static FolderEntity folder(String path) {
        var folder = mock(FolderEntity.class);
        var id = UUID.randomUUID();
        when(folder.getId()).thenReturn(id);
        when(folder.getFullPath()).thenReturn(path);
        return folder;
    }

    private static FileFolderLinkEntity link(FileEntity file, FolderEntity folder) {
        var link = mock(FileFolderLinkEntity.class);
        when(link.getFile()).thenReturn(file);
        when(link.getFolder()).thenReturn(folder);
        return link;
    }
}
