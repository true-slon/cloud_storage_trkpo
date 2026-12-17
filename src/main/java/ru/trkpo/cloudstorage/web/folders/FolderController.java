package ru.trkpo.cloudstorage.web.folders;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import ru.trkpo.cloudstorage.application.filesystem.CreateFolderCommand;
import ru.trkpo.cloudstorage.application.filesystem.FolderItemResponse;
import ru.trkpo.cloudstorage.application.filesystem.FolderListingResponse;
import ru.trkpo.cloudstorage.application.filesystem.FolderService;
import ru.trkpo.cloudstorage.web.security.AccessTokenFilter;

import java.util.UUID;

@RestController
@RequestMapping("/api/folders")
public class FolderController {

    private final FolderService folderService;

    public FolderController(FolderService folderService) {
        this.folderService = folderService;
    }

    @GetMapping
    public FolderListingResponse list(
            @RequestParam(required = false) UUID parentId,
            HttpServletRequest request
    ) {
        return folderService.list(userId(request), parentId, request.getRemoteAddr());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public FolderItemResponse create(
            @RequestBody(required = false) CreateFolderRequest body,
            HttpServletRequest request
    ) {
        return folderService.create(new CreateFolderCommand(
                userId(request),
                body == null ? null : body.folderName(),
                body == null ? null : body.parentFolderId(),
                request.getRemoteAddr()
        ));
    }

    private static UUID userId(HttpServletRequest request) {
        return (UUID) request.getAttribute(AccessTokenFilter.AUTHENTICATED_USER_ID);
    }
}
