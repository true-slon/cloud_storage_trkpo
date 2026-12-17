package ru.trkpo.cloudstorage.web.download;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.http.ResponseEntity;
import ru.trkpo.cloudstorage.application.download.DownloadException;
import ru.trkpo.cloudstorage.application.download.DownloadService;
import ru.trkpo.cloudstorage.web.api.ApiProblem;
import ru.trkpo.cloudstorage.web.security.AccessTokenFilter;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api")
public class DownloadController {

    private final DownloadService downloadService;

    public DownloadController(DownloadService downloadService) {
        this.downloadService = downloadService;
    }

    public record DownloadRequest(List<UUID> fileIds, List<UUID> folderIds) {
    }

    @GetMapping("/files/{fileId}/download")
    public void file(
            @PathVariable UUID fileId,
            HttpServletRequest request,
            HttpServletResponse response
    ) throws IOException {
        var file = downloadService.openFile(userId(request), fileId);
        try (InputStream content = file.content()) {
            attachment(response, file.name(), MediaType.APPLICATION_OCTET_STREAM_VALUE);
            response.setContentLengthLong(file.size());
            content.transferTo(response.getOutputStream());
        }
    }

    // Пишем синхронно: асинхронный ответ оборвал бы большие архивы по таймауту.
    @PostMapping("/download")
    public void archive(
            @RequestBody DownloadRequest body,
            HttpServletRequest request,
            HttpServletResponse response
    ) throws IOException {
        var entries = downloadService.planArchive(
                userId(request),
                body.fileIds() == null ? List.of() : body.fileIds(),
                body.folderIds() == null ? List.of() : body.folderIds()
        );
        attachment(response, "download.zip", "application/zip");
        downloadService.writeArchive(entries, response.getOutputStream());
    }

    @ExceptionHandler(DownloadException.class)
    public ResponseEntity<ApiProblem> handle(DownloadException exception, HttpServletResponse response) {
        if (response.isCommitted()) {
            // Часть архива уже отправлена: обрываем соединение, а не дописываем JSON в файл.
            throw exception;
        }
        response.reset();
        return ResponseEntity.status(exception.status())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(new ApiProblem(
                        "about:blank",
                        "Download failed",
                        exception.status(),
                        exception.getMessage(),
                        exception.code()
                ));
    }

    private static UUID userId(HttpServletRequest request) {
        return (UUID) request.getAttribute(AccessTokenFilter.AUTHENTICATED_USER_ID);
    }

    private static void attachment(HttpServletResponse response, String name, String contentType) {
        response.setContentType(contentType);
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                .filename(name, StandardCharsets.UTF_8)
                .build()
                .toString());
    }
}
