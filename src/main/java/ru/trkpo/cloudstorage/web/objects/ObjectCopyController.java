package ru.trkpo.cloudstorage.web.objects;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import ru.trkpo.cloudstorage.application.filesystem.CopyObjectsCommand;
import ru.trkpo.cloudstorage.application.filesystem.CopyObjectsResponse;
import ru.trkpo.cloudstorage.application.filesystem.ObjectCopyService;
import ru.trkpo.cloudstorage.web.security.AccessTokenFilter;

import java.util.UUID;

@RestController
@RequestMapping("/api/objects")
public class ObjectCopyController {

    private final ObjectCopyService objectCopyService;

    public ObjectCopyController(ObjectCopyService objectCopyService) {
        this.objectCopyService = objectCopyService;
    }

    @PostMapping("/copy")
    public CopyObjectsResponse copy(@Valid @RequestBody CopyObjectsRequest body, HttpServletRequest request) {
        return objectCopyService.copy(new CopyObjectsCommand(
                (UUID) request.getAttribute(AccessTokenFilter.AUTHENTICATED_USER_ID),
                body.objects(),
                body.destinationFolderId(),
                request.getRemoteAddr()
        ));
    }
}
