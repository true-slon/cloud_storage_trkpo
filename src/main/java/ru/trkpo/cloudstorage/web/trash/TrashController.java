package ru.trkpo.cloudstorage.web.trash;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import ru.trkpo.cloudstorage.application.trash.MoveToTrashCommand;
import ru.trkpo.cloudstorage.application.trash.MoveToTrashResult;
import ru.trkpo.cloudstorage.application.trash.PermanentDeleteResult;
import ru.trkpo.cloudstorage.application.trash.TrashHardDeleteService;
import ru.trkpo.cloudstorage.application.trash.TrashService;
import ru.trkpo.cloudstorage.application.trash.TrashItemResponse;
import ru.trkpo.cloudstorage.application.trash.TrashRecoveryService;
import ru.trkpo.cloudstorage.application.trash.TrashRestoreResponse;
import ru.trkpo.cloudstorage.web.security.AccessTokenFilter;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api")
public class TrashController {

    private final TrashService trashService;
    private final TrashRecoveryService trashRecoveryService;
    private final TrashHardDeleteService trashHardDeleteService;

    public TrashController(
            TrashService trashService,
            TrashRecoveryService trashRecoveryService,
            TrashHardDeleteService trashHardDeleteService
    ) {
        this.trashService = trashService;
        this.trashRecoveryService = trashRecoveryService;
        this.trashHardDeleteService = trashHardDeleteService;
    }

    @GetMapping("/trash")
    public List<TrashItemResponse> listTrash(HttpServletRequest request) {
        return trashRecoveryService.list(
                userId(request),
                request.getRemoteAddr()
        );
    }

    @PostMapping("/trash/{trashEntryId}/restore")
    public TrashRestoreResponse restore(
            @PathVariable UUID trashEntryId,
            HttpServletRequest request
    ) {
        return trashRecoveryService.restore(
                userId(request),
                trashEntryId,
                request.getRemoteAddr()
        );
    }

    @DeleteMapping("/trash/{trashEntryId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deletePermanently(
            @PathVariable UUID trashEntryId,
            HttpServletRequest request
    ) {
        trashHardDeleteService.deleteOne(
                userId(request),
                trashEntryId,
                request.getRemoteAddr()
        );
    }

    @DeleteMapping("/trash")
    public PermanentDeleteResult emptyTrash(HttpServletRequest request) {
        return trashHardDeleteService.emptyTrash(userId(request), request.getRemoteAddr());
    }

    @DeleteMapping("/files/{fileId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteFile(@PathVariable UUID fileId, HttpServletRequest request) {
        trashService.moveToTrash(command(List.of(fileId), List.of(), request));
    }

    @DeleteMapping("/folders/{folderId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteFolder(@PathVariable UUID folderId, HttpServletRequest request) {
        trashService.moveToTrash(command(List.of(), List.of(folderId), request));
    }

    @PostMapping("/trash")
    public MoveToTrashResult deleteSelected(
            @RequestBody(required = false) MoveToTrashRequest body,
            HttpServletRequest request
    ) {
        return trashService.moveToTrash(command(
                body == null ? null : body.fileIds(),
                body == null ? null : body.folderIds(),
                request
        ));
    }

    private static MoveToTrashCommand command(
            List<UUID> fileIds,
            List<UUID> folderIds,
            HttpServletRequest request
    ) {
        return new MoveToTrashCommand(
                (UUID) request.getAttribute(AccessTokenFilter.AUTHENTICATED_USER_ID),
                fileIds,
                folderIds,
                request.getRemoteAddr()
        );
    }

    private static UUID userId(HttpServletRequest request) {
        return (UUID) request.getAttribute(AccessTokenFilter.AUTHENTICATED_USER_ID);
    }
}
