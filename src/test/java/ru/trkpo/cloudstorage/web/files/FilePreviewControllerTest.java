package ru.trkpo.cloudstorage.web.files;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import ru.trkpo.cloudstorage.application.port.StoragePort;
import ru.trkpo.cloudstorage.application.preview.PreviewContentService;
import ru.trkpo.cloudstorage.application.storage.FileStorage;
import ru.trkpo.cloudstorage.persistence.entity.FileEntity;
import ru.trkpo.cloudstorage.persistence.entity.FilePreviewStatus;
import ru.trkpo.cloudstorage.persistence.repository.FileFolderLinkRepository;
import ru.trkpo.cloudstorage.persistence.repository.FileRepository;
import ru.trkpo.cloudstorage.web.security.AccessTokenFilter;

import java.io.ByteArrayInputStream;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class FilePreviewControllerTest {

    private final UUID ownerId = UUID.randomUUID();
    private final UUID fileId = UUID.randomUUID();
    private final FileEntity file = mock(FileEntity.class);
    private final StoragePort storage = mock(StoragePort.class);
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        var files = mock(FileRepository.class);
        when(files.findForPreviewByIdAndOwner_IdAndDeletedFalse(fileId, ownerId)).thenReturn(Optional.of(file));
        when(file.getName()).thenReturn("file");
        mvc = MockMvcBuilders.standaloneSetup(new FilePreviewController(new PreviewContentService(
                        new FileStorage(files, mock(FileFolderLinkRepository.class)), storage
                )))
                .setControllerAdvice(new FilePreviewExceptionHandler())
                .build();
    }

    @ParameterizedTest
    @CsvSource({
            "image/png, PENDING, 409, PREVIEW_NOT_READY",
            "video/mp4, PENDING, 409, PREVIEW_NOT_READY",
            "image/png, FAILED, 422, PREVIEW_GENERATION_FAILED",
            "video/mp4, FAILED, 422, PREVIEW_GENERATION_FAILED",
            "image/png, UNSUPPORTED, 415, UNSUPPORTED_TYPE",
            "video/mp4, READY, 422, PREVIEW_GENERATION_FAILED"
    })
    void unavailablePreviewNeverReadsStorage(String mime, FilePreviewStatus state, int httpStatus, String code)
            throws Exception {
        when(file.getMimeType()).thenReturn(mime);
        when(file.getPreviewStatus()).thenReturn(state);
        preview().andExpect(status().is(httpStatus))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.status").value(httpStatus))
                .andExpect(jsonPath("$.code").value(code));
        verifyNoInteractions(storage);
    }

    @Test
    void pendingVideoBecomesAvailableOnNextRequest() throws Exception {
        when(file.getMimeType()).thenReturn("video/mp4");
        when(file.getPreviewStatus()).thenReturn(FilePreviewStatus.PENDING, FilePreviewStatus.READY);
        when(file.getPreviewStorageKey()).thenReturn("video.webm");
        when(storage.size("video.webm")).thenReturn(2L);
        when(storage.retrieve("video.webm")).thenReturn(new ByteArrayInputStream(new byte[]{1, 2}));

        preview().andExpect(status().isConflict());
        preview().andExpect(status().isOk())
                .andExpect(content().contentType("video/webm"))
                .andExpect(content().bytes(new byte[]{1, 2}));
    }

    @ParameterizedTest
    @ValueSource(strings = {"application/pdf", "text/plain", "audio/mpeg"})
    void directPreviewUsesTheOriginalRegardlessOfGenerationStatus(String mime) throws Exception {
        when(file.getMimeType()).thenReturn(mime);
        when(file.getPreviewStatus()).thenReturn(FilePreviewStatus.FAILED);
        when(file.getStorageObjectKey()).thenReturn("original");
        when(file.getSizeBytes()).thenReturn(1L);
        when(storage.retrieve("original")).thenReturn(new ByteArrayInputStream(new byte[]{1}));
        preview().andExpect(status().isOk()).andExpect(content().bytes(new byte[]{1}));
    }

    private ResultActions preview() throws Exception {
        return mvc.perform(get("/api/files/{id}/preview", fileId)
                .requestAttr(AccessTokenFilter.AUTHENTICATED_USER_ID, ownerId));
    }
}
