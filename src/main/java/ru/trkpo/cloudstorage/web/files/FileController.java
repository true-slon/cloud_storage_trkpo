package ru.trkpo.cloudstorage.web.files;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import ru.trkpo.cloudstorage.application.filesystem.FileItemResponse;
import ru.trkpo.cloudstorage.application.filesystem.FileUploadService;
import ru.trkpo.cloudstorage.application.filesystem.UploadError;
import ru.trkpo.cloudstorage.application.filesystem.UploadException;
import ru.trkpo.cloudstorage.application.filesystem.UploadFileCommand;
import ru.trkpo.cloudstorage.web.security.AccessTokenFilter;

import java.io.IOException;
import java.util.UUID;

@RestController
@RequestMapping("/api/files")
public class FileController {

    private final FileUploadService fileUploadService;

    public FileController(FileUploadService fileUploadService) {
        this.fileUploadService = fileUploadService;
    }

    @PostMapping(consumes = "multipart/form-data")
    @ResponseStatus(HttpStatus.CREATED)
    public FileItemResponse upload(
            @RequestParam(required = false) UUID parentFolderId,
            @RequestPart("file") MultipartFile file,
            HttpServletRequest request
    ) {
        try (var content = file.getInputStream()) {
            return fileUploadService.upload(new UploadFileCommand(
                    (UUID) request.getAttribute(AccessTokenFilter.AUTHENTICATED_USER_ID),
                    parentFolderId,
                    file.getOriginalFilename(),
                    file.getContentType(),
                    file.getSize(),
                    content,
                    request.getRemoteAddr()
            ));
        } catch (IOException exception) {
            throw new UploadException(UploadError.FILE_READ_FAILED, exception);
        }
    }
}
