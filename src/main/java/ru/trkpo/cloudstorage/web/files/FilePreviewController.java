package ru.trkpo.cloudstorage.web.files;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import ru.trkpo.cloudstorage.application.preview.PreviewContent;
import ru.trkpo.cloudstorage.application.preview.PreviewContentService;
import ru.trkpo.cloudstorage.web.security.AccessTokenFilter;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

@RestController
@RequestMapping("/api/files")
public class FilePreviewController {

    private final PreviewContentService previewContentService;

    public FilePreviewController(PreviewContentService previewContentService) {
        this.previewContentService = previewContentService;
    }

    @GetMapping("/{fileId}/preview")
    public ResponseEntity<InputStreamResource> preview(
            @PathVariable UUID fileId,
            @RequestHeader(value = HttpHeaders.RANGE, required = false) String rangeHeader,
            HttpServletRequest request
    ) {
        UUID userId = (UUID) request.getAttribute(AccessTokenFilter.AUTHENTICATED_USER_ID);
        PreviewContent preview = previewContentService.open(userId, fileId, rangeHeader);
        var response = ResponseEntity.status(
                        preview.partial()
                                ? HttpStatus.PARTIAL_CONTENT
                                : HttpStatus.OK
                )
                .contentType(MediaType.parseMediaType(preview.contentType()))
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.ACCEPT_RANGES, "bytes")
                .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.inline()
                                .filename(preview.fileName(), StandardCharsets.UTF_8)
                                .build()
                                .toString()
                )
                .contentLength(preview.contentLength());
        if (preview.partial()) {
            response.header(
                    HttpHeaders.CONTENT_RANGE,
                    "bytes " + preview.rangeStart() + "-"
                            + (preview.rangeStart() + preview.contentLength() - 1)
                            + "/" + preview.totalLength()
            );
        }
        return response.body(new InputStreamResource(preview.content()));
    }
}
