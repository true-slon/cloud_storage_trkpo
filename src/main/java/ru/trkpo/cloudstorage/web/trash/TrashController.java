package ru.trkpo.cloudstorage.web.trash;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import ru.trkpo.cloudstorage.application.trash.MoveToTrashCommand;
import ru.trkpo.cloudstorage.application.trash.MoveToTrashResult;
import ru.trkpo.cloudstorage.application.trash.TrashService;
import ru.trkpo.cloudstorage.web.security.AccessTokenFilter;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api")
public class TrashController {

    private final TrashService trashService;

    public TrashController(TrashService trashService) {
        this.trashService = trashService;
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
}
