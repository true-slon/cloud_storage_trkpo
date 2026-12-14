package ru.trkpo.cloudstorage.application.search;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.trkpo.cloudstorage.application.filesystem.FileCategory;
import ru.trkpo.cloudstorage.persistence.entity.FileEntity;
import ru.trkpo.cloudstorage.persistence.entity.FolderEntity;
import ru.trkpo.cloudstorage.persistence.repository.FileFolderLinkRepository;
import ru.trkpo.cloudstorage.persistence.repository.FileRepository;
import ru.trkpo.cloudstorage.persistence.repository.FolderRepository;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class SearchService {

    private final FolderRepository folderRepository;
    private final FileRepository fileRepository;
    private final FileFolderLinkRepository fileFolderLinkRepository;

    public SearchService(
            FolderRepository folderRepository,
            FileRepository fileRepository,
            FileFolderLinkRepository fileFolderLinkRepository
    ) {
        this.folderRepository = folderRepository;
        this.fileRepository = fileRepository;
        this.fileFolderLinkRepository = fileFolderLinkRepository;
    }

    @Transactional(readOnly = true)
    public List<SearchResultResponse> search(UUID userId, String query) {
        return search(userId, query, null);
    }

    @Transactional(readOnly = true)
    public List<SearchResultResponse> search(UUID userId, String query, FileCategory category) {
        if (query == null || query.isBlank()) {
            return List.of();
        }

        String searchTerm = query.strip();
        var folders = category == null
                ? folderRepository.findByOwner_IdAndNameContainingIgnoreCaseOrderByNameAsc(
                        userId,
                        searchTerm
                )
                : List.<FolderEntity>of();
        var files = fileRepository.findByOwner_IdAndDeletedFalseAndNameContainingIgnoreCaseOrderByNameAsc(
                        userId,
                        searchTerm
                ).stream()
                .filter(file -> category == null
                        || FileCategory.fromMimeType(file.getMimeType()) == category)
                .toList();

        Map<UUID, FolderEntity> parentFolders = files.isEmpty()
                ? Map.of()
                : fileFolderLinkRepository.findByFile_IdIn(
                                files.stream().map(FileEntity::getId).toList()
                        ).stream()
                        .collect(Collectors.toMap(
                                link -> link.getFile().getId(),
                                link -> link.getFolder(),
                                (first, ignored) -> first
                        ));

        var results = new ArrayList<SearchResultResponse>(folders.size() + files.size());
        folders.stream().map(SearchService::toFolderResult).forEach(results::add);
        files.stream()
                .map(file -> toFileResult(file, parentFolders.get(file.getId())))
                .forEach(results::add);
        results.sort(Comparator.comparing(
                        SearchResultResponse::name,
                        String.CASE_INSENSITIVE_ORDER
                )
                .thenComparing(SearchResultResponse::type)
                .thenComparing(result -> result.id().toString()));
        return List.copyOf(results);
    }

    private static SearchResultResponse toFolderResult(FolderEntity folder) {
        return new SearchResultResponse(
                folder.getId(),
                SearchResultType.FOLDER,
                null,
                folder.getName(),
                folder.getFullPath(),
                folder.getParent() == null ? null : folder.getParent().getId(),
                null,
                null,
                folder.getUpdatedAt()
        );
    }

    private static SearchResultResponse toFileResult(FileEntity file, FolderEntity parent) {
        String parentPath = parent == null ? "" : parent.getFullPath();
        return new SearchResultResponse(
                file.getId(),
                SearchResultType.FILE,
                FileCategory.fromMimeType(file.getMimeType()),
                file.getName(),
                parentPath + "/" + file.getName(),
                parent == null ? null : parent.getId(),
                file.getMimeType(),
                file.getSizeBytes(),
                file.getUpdatedAt()
        );
    }
}
