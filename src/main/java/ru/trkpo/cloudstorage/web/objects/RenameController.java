package ru.trkpo.cloudstorage.web.objects;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import ru.trkpo.cloudstorage.application.filesystem.FolderItemResponse;
import ru.trkpo.cloudstorage.application.filesystem.RenameDTOs;
import ru.trkpo.cloudstorage.application.filesystem.RenameService;
import ru.trkpo.cloudstorage.web.security.AccessTokenFilter;

import java.util.UUID;

@RestController
@RequestMapping("/api")
public class RenameController {

    private final RenameService renameService;

    public RenameController(RenameService renameService) {
        this.renameService = renameService;
    }

    @PatchMapping("/files/{fileId}")
    public RenameDTOs.RenamedFileResponse renameFile(
            @PathVariable UUID fileId,
            @RequestBody RenameDTOs.RenameRequest request,
            HttpServletRequest httpRequest
    ) {
        return renameService.renameFile(
                userId(httpRequest),
                fileId,
                request == null ? null : request.name(),
                httpRequest.getRemoteAddr()
        );
    }

    @PatchMapping("/folders/{folderId}")
    public FolderItemResponse renameFolder(
            @PathVariable UUID folderId,
            @RequestBody RenameDTOs.RenameRequest request,
            HttpServletRequest httpRequest
    ) {
        return renameService.renameFolder(
                userId(httpRequest),
                folderId,
                request == null ? null : request.name(),
                httpRequest.getRemoteAddr()
        );
    }

    private static UUID userId(HttpServletRequest request) {
        return (UUID) request.getAttribute(AccessTokenFilter.AUTHENTICATED_USER_ID);
    }
}
