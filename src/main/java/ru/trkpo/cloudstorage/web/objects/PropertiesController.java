package ru.trkpo.cloudstorage.web.objects;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import ru.trkpo.cloudstorage.application.filesystem.PropertiesDTOs;
import ru.trkpo.cloudstorage.application.filesystem.PropertiesService;
import ru.trkpo.cloudstorage.web.security.AccessTokenFilter;

import java.util.UUID;

@RestController
@RequestMapping("/api")
public class PropertiesController {

    private final PropertiesService propertiesService;

    public PropertiesController(PropertiesService propertiesService) {
        this.propertiesService = propertiesService;
    }

    @GetMapping("/files/{fileId}/properties")
    public ResponseEntity<PropertiesDTOs.ObjectProperties> fileProperties(
            @PathVariable UUID fileId,
            HttpServletRequest request
    ) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(propertiesService.fileProperties(userId(request), fileId));
    }

    @GetMapping("/folders/{folderId}/properties")
    public ResponseEntity<PropertiesDTOs.ObjectProperties> folderProperties(
            @PathVariable UUID folderId,
            HttpServletRequest request
    ) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(propertiesService.folderProperties(userId(request), folderId));
    }

    private static UUID userId(HttpServletRequest request) {
        return (UUID) request.getAttribute(AccessTokenFilter.AUTHENTICATED_USER_ID);
    }
}
