package ru.trkpo.cloudstorage.web.objects;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import ru.trkpo.cloudstorage.application.filesystem.MoveObjectsCommand;
import ru.trkpo.cloudstorage.application.filesystem.MoveObjectsResponse;
import ru.trkpo.cloudstorage.application.filesystem.ObjectMoveService;
import ru.trkpo.cloudstorage.web.security.AccessTokenFilter;

import java.util.UUID;

@RestController
@RequestMapping("/api/objects")
public class ObjectMoveController {

    private final ObjectMoveService objectMoveService;

    public ObjectMoveController(ObjectMoveService objectMoveService) {
        this.objectMoveService = objectMoveService;
    }

    @PostMapping("/move")
    public MoveObjectsResponse move(@Valid @RequestBody MoveObjectsRequest body, HttpServletRequest request) {
        return objectMoveService.move(new MoveObjectsCommand(
                (UUID) request.getAttribute(AccessTokenFilter.AUTHENTICATED_USER_ID),
                body.objects(),
                body.destinationFolderId(),
                request.getRemoteAddr()
        ));
    }
}
