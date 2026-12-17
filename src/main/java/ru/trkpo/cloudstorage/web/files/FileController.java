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
import ru.trkpo.cloudstorage.application.filesystem.UploadFileCommand;
import ru.trkpo.cloudstorage.application.filesystem.UploadResolution;
import ru.trkpo.cloudstorage.web.security.AccessTokenFilter;

import java.util.List;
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
        return fileUploadService.upload(command(file, parentFolderId, request));
    }

    @PostMapping(path = "/batch", consumes = "multipart/form-data")
    @ResponseStatus(HttpStatus.CREATED)
    public List<FileItemResponse> uploadBatch(
            @RequestParam(required = false) UUID parentFolderId,
            @RequestPart("files") List<MultipartFile> files,
            @RequestPart(value = "resolutions", required = false) List<UploadResolution> resolutions,
            HttpServletRequest request
    ) {
        var commands = files.stream()
                .map(file -> command(file, parentFolderId, request))
                .toList();
        return fileUploadService.uploadBatch(commands, resolutions);
    }

    private static UploadFileCommand command(
            MultipartFile file,
            UUID parentFolderId,
            HttpServletRequest request
    ) {
        return new UploadFileCommand(
                (UUID) request.getAttribute(AccessTokenFilter.AUTHENTICATED_USER_ID),
                parentFolderId,
                file.getOriginalFilename(),
                file.getContentType(),
                file.getSize(),
                file::getInputStream,
                request.getRemoteAddr()
        );
    }
}
