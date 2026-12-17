package ru.trkpo.cloudstorage.web.objects;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import ru.trkpo.cloudstorage.application.filesystem.NameDTOs;
import ru.trkpo.cloudstorage.application.filesystem.NameService;
import ru.trkpo.cloudstorage.application.filesystem.ObjectType;
import ru.trkpo.cloudstorage.web.security.AccessTokenFilter;

import java.util.UUID;

@RestController
@RequestMapping("/api/objects")
public class ObjectNameController {

    private final NameService nameService;

    public ObjectNameController(NameService nameService) {
        this.nameService = nameService;
    }

    @GetMapping("/check-name")
    public NameDTOs.CheckNameResponse checkName(
            @RequestParam(required = false) UUID parentFolderId,
            @RequestParam String name,
            @RequestParam(required = false) ObjectType type,
            @RequestParam(required = false) ObjectType excludeType,
            @RequestParam(required = false) UUID excludeId,
            HttpServletRequest request
    ) {
        ObjectType effectiveType = type != null
                ? type
                : (excludeType != null ? excludeType : ObjectType.FOLDER);
        return nameService.checkName(
                userId(request),
                parentFolderId,
                name,
                effectiveType,
                excludeType,
                excludeId
        );
    }

    @GetMapping("/generate-copy-name")
    public NameDTOs.GenerateCopyNameResponse generateCopyName(
            @RequestParam(required = false) UUID folderId,
            @RequestParam String name,
            @RequestParam ObjectType type,
            HttpServletRequest request
    ) {
        String generated = nameService.generateCopyName(
                userId(request),
                folderId,
                name,
                type
        );
        return new NameDTOs.GenerateCopyNameResponse(generated);
    }

    private static UUID userId(HttpServletRequest request) {
        return (UUID) request.getAttribute(AccessTokenFilter.AUTHENTICATED_USER_ID);
    }
}
