package ru.trkpo.cloudstorage.web.download;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import ru.trkpo.cloudstorage.application.download.ArchiveReads;
import ru.trkpo.cloudstorage.application.download.DownloadException;
import ru.trkpo.cloudstorage.application.download.DownloadService;
import ru.trkpo.cloudstorage.application.download.SharedLinkService;
import ru.trkpo.cloudstorage.web.api.ApiProblem;
import ru.trkpo.cloudstorage.web.security.AccessTokenFilter;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequiredArgsConstructor
public class DownloadController {

    private final DownloadService downloadService;
    private final SharedLinkService sharedLinks;

    public record DownloadRequest(List<UUID> fileIds, List<UUID> folderIds) {
    }

    @GetMapping("/api/files/{fileId}/download")
    public void file(
            @PathVariable UUID fileId,
            HttpServletRequest request,
            HttpServletResponse response
    ) throws IOException {
        writeFile(downloadService.openFile(userId(request), fileId), response);
    }

    private void writeFile(DownloadService.SingleFile file, HttpServletResponse response) throws IOException {
        try (InputStream content = file.content()) {
            attachment(response, file.name(), MediaType.APPLICATION_OCTET_STREAM_VALUE);
            response.setContentLengthLong(file.size());
            content.transferTo(response.getOutputStream());
        }
    }

    // Пишем синхронно: асинхронный ответ оборвал бы большие архивы по таймауту.
    @PostMapping("/api/download")
    public void archive(
            @RequestBody DownloadRequest body,
            HttpServletRequest request,
            HttpServletResponse response
    ) throws IOException {
        var archive = downloadService.planArchive(
                userId(request),
                body.fileIds() == null ? List.of() : body.fileIds(),
                body.folderIds() == null ? List.of() : body.folderIds()
        );
        writeArchive(archive, response);
    }

    private void writeArchive(ArchiveReads.Archive archive, HttpServletResponse response) throws IOException {
        try (archive) {
            attachment(response, "download.zip", "application/zip");
            downloadService.writeArchive(archive.entries(), response.getOutputStream());
        }
    }

    public record ShareRequest(Instant expiresAt) {}

    @PostMapping("/app/v1/share/{type:file|folder}/{id}")
    @ResponseStatus(HttpStatus.CREATED)
    public SharedLinkService.CreatedLink share(@PathVariable String type, @PathVariable UUID id,
                                               @RequestBody ShareRequest body, HttpServletRequest request,
                                               HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        return sharedLinks.create(userId(request), id, type.equals("folder"), body.expiresAt());
    }

    @DeleteMapping("/app/v1/share/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revoke(@PathVariable UUID id, HttpServletRequest request) {
        sharedLinks.revoke(userId(request), id);
    }

    @GetMapping({"/app/v1/public/share/{token}", "/app/v4/public/share/{token}"})
    public void publicDownload(@PathVariable String token, HttpServletResponse response) throws IOException {
        try {
            switch (sharedLinks.open(token)) {
                case ArchiveReads.Archive archive -> writeArchive(archive, response);
                case DownloadService.SingleFile file -> writeFile(file, response);
            }
        } catch (DownloadException failure) {
            if (response.isCommitted()) throw failure;
            response.reset();
            response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
            response.setStatus(failure.status());
            response.setContentType("text/plain;charset=UTF-8");
            response.getWriter().write(failure.status() == 404 ? "Ссылка не найдена или истекла" : failure.getMessage());
        }
    }

    @ExceptionHandler(DownloadException.class)
    public ResponseEntity<ApiProblem> handle(DownloadException exception, HttpServletResponse response) {
        if (response.isCommitted()) {
            // Часть архива уже отправлена: обрываем соединение, а не дописываем JSON в файл.
            throw exception;
        }
        response.reset();
        return new ApiProblem("about:blank", "Download failed", exception.status(),
                exception.getMessage(), exception.code()).response();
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
