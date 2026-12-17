package ru.trkpo.cloudstorage.web.objects;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import ru.trkpo.cloudstorage.application.audit.OperationLogService;
import ru.trkpo.cloudstorage.application.filesystem.CopyItemResult;
import ru.trkpo.cloudstorage.application.filesystem.CopyObjectsCommand;
import ru.trkpo.cloudstorage.application.filesystem.CopyObjectsResponse;
import ru.trkpo.cloudstorage.application.filesystem.MoveObjectType;
import ru.trkpo.cloudstorage.application.filesystem.ObjectCopyError;
import ru.trkpo.cloudstorage.application.filesystem.ObjectCopyException;
import ru.trkpo.cloudstorage.application.filesystem.ObjectCopyService;
import ru.trkpo.cloudstorage.application.filesystem.ObjectReference;
import ru.trkpo.cloudstorage.web.security.AccessTokenFilter;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentCaptor.forClass;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ObjectCopyControllerTest {

    private final ObjectCopyService service = mock(ObjectCopyService.class);
    private final OperationLogService operationLogService = mock(OperationLogService.class);
    private final MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new ObjectCopyController(service))
            .setControllerAdvice(new ObjectCopyExceptionHandler(operationLogService))
            .build();

    @Test
    void mapsPostCopyToApplicationService() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID sourceId = UUID.randomUUID();
        UUID copyId = UUID.randomUUID();
        UUID targetFolderId = UUID.randomUUID();
        when(service.copy(any())).thenReturn(new CopyObjectsResponse(List.of(
                new CopyItemResult(MoveObjectType.FILE, sourceId, copyId)
        )));

        mockMvc.perform(post("/api/objects/copy")
                        .requestAttr(AccessTokenFilter.AUTHENTICATED_USER_ID, userId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "objects": [{"type": "FILE", "id": "%s"}],
                                  "targetFolderId": "%s"
                                }
                                """.formatted(sourceId, targetFolderId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results[0].sourceId").value(sourceId.toString()))
                .andExpect(jsonPath("$.results[0].id").value(copyId.toString()));

        var command = forClass(CopyObjectsCommand.class);
        verify(service).copy(command.capture());
        assertEquals(new CopyObjectsCommand(
                userId,
                List.of(new ObjectReference(MoveObjectType.FILE, sourceId)),
                targetFolderId,
                "127.0.0.1"
        ), command.getValue());
    }

    @Test
    void mapsMissingTargetFolderIdToRootCommand() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID sourceId = UUID.randomUUID();
        when(service.copy(any())).thenReturn(new CopyObjectsResponse(List.of()));

        mockMvc.perform(post("/api/objects/copy")
                        .requestAttr(AccessTokenFilter.AUTHENTICATED_USER_ID, userId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "objects": [{"type": "FILE", "id": "%s"}]
                                }
                                """.formatted(sourceId)))
                .andExpect(status().isOk());

        var command = forClass(CopyObjectsCommand.class);
        verify(service).copy(command.capture());
        assertEquals(new CopyObjectsCommand(
                userId,
                List.of(new ObjectReference(MoveObjectType.FILE, sourceId)),
                null,
                "127.0.0.1"
        ), command.getValue());
    }

    @Test
    void mapsQuotaFailureTo507ProblemResponse() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID sourceId = UUID.randomUUID();
        UUID targetFolderId = UUID.randomUUID();
        when(service.copy(any())).thenThrow(
                new ObjectCopyException(ObjectCopyError.STORAGE_QUOTA_EXCEEDED)
        );

        mockMvc.perform(post("/api/objects/copy")
                        .requestAttr(AccessTokenFilter.AUTHENTICATED_USER_ID, userId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "objects": [{"type": "FILE", "id": "%s"}],
                                  "targetFolderId": "%s"
                                }
                                """.formatted(sourceId, targetFolderId)))
                .andExpect(status().isInsufficientStorage())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("STORAGE_QUOTA_EXCEEDED"));
    }
}
