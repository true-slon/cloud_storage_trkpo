package ru.trkpo.cloudstorage.web.objects;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import ru.trkpo.cloudstorage.application.audit.OperationLogService;
import ru.trkpo.cloudstorage.application.audit.OperationContext;
import ru.trkpo.cloudstorage.application.filesystem.MoveItemResult;
import ru.trkpo.cloudstorage.application.filesystem.MoveConflictResolution;
import ru.trkpo.cloudstorage.application.filesystem.MoveObjectsResponse;
import ru.trkpo.cloudstorage.application.filesystem.MoveObjectsCommand;
import ru.trkpo.cloudstorage.application.filesystem.ObjectMoveError;
import ru.trkpo.cloudstorage.application.filesystem.ObjectMoveException;
import ru.trkpo.cloudstorage.application.filesystem.ObjectMoveService;
import ru.trkpo.cloudstorage.application.filesystem.ObjectMoveStatus;
import ru.trkpo.cloudstorage.application.filesystem.ObjectReference;
import ru.trkpo.cloudstorage.application.filesystem.MoveObjectType;
import ru.trkpo.cloudstorage.web.security.AccessTokenFilter;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentCaptor.forClass;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ObjectMoveControllerTest {

    private final ObjectMoveService service = mock(ObjectMoveService.class);
    private final OperationLogService operationLogService = mock(OperationLogService.class);
    private final MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new ObjectMoveController(service))
            .setControllerAdvice(new ObjectMoveExceptionHandler(operationLogService))
            .build();

    @Test
    void mapsPostMoveToApplicationService() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID fileId = UUID.randomUUID();
        UUID destinationId = UUID.randomUUID();
        when(service.move(any())).thenReturn(new MoveObjectsResponse(List.of(new MoveItemResult(
                MoveObjectType.FILE,
                fileId,
                ObjectMoveStatus.MOVED
        ))));

        mockMvc.perform(post("/api/objects/move")
                        .requestAttr(AccessTokenFilter.AUTHENTICATED_USER_ID, userId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "objects": [{"type": "FILE", "id": "%s"}],
                                  "destinationFolderId": "%s"
                                }
                                """.formatted(fileId, destinationId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results[0].status").value("MOVED"))
                .andExpect(jsonPath("$.results[0].id").value(fileId.toString()));

        var command = forClass(MoveObjectsCommand.class);
        verify(service).move(command.capture());
        assertEquals(new MoveObjectsCommand(
                userId,
                List.of(new ObjectReference(MoveObjectType.FILE, fileId)),
                destinationId,
                "127.0.0.1"
        ), command.getValue());
    }

    @Test
    void mapsPerObjectResolutionAndConflictStatus() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID fileId = UUID.randomUUID();
        UUID destinationId = UUID.randomUUID();
        when(service.move(any())).thenReturn(new MoveObjectsResponse(List.of(new MoveItemResult(
                MoveObjectType.FILE,
                fileId,
                ObjectMoveStatus.CONFLICT
        ))));

        mockMvc.perform(post("/api/objects/move")
                        .requestAttr(AccessTokenFilter.AUTHENTICATED_USER_ID, userId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "objects": [{
                                    "type": "FILE",
                                    "id": "%s",
                                    "resolution": "RENAME",
                                    "newName": "renamed.pdf"
                                  }],
                                  "destinationFolderId": "%s"
                                }
                                """.formatted(fileId, destinationId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results[0].status").value("CONFLICT"));

        var command = forClass(MoveObjectsCommand.class);
        verify(service).move(command.capture());
        assertEquals(new MoveObjectsCommand(
                userId,
                List.of(new ObjectReference(
                        MoveObjectType.FILE,
                        fileId,
                        MoveConflictResolution.RENAME,
                        "renamed.pdf"
                )),
                destinationId,
                "127.0.0.1"
        ), command.getValue());
    }

    @Test
    void mapsMovingFolderIntoItselfToRussianProblemResponse() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID folderId = UUID.randomUUID();
        when(service.move(any())).thenThrow(
                new ObjectMoveException(ObjectMoveError.CANNOT_MOVE_TO_SELF_OR_DESCENDANT)
        );

        mockMvc.perform(post("/api/objects/move")
                        .requestAttr(AccessTokenFilter.AUTHENTICATED_USER_ID, userId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "objects": [{"type": "FOLDER", "id": "%s"}],
                                  "destinationFolderId": "%s"
                                }
                                """.formatted(folderId, folderId)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Нельзя поместить папку в саму себя или в её подпапку"))
                .andExpect(jsonPath("$.code").value("CANNOT_MOVE_TO_SELF_OR_DESCENDANT"));

        verify(operationLogService).recordFailure(
                new OperationContext(userId, "OBJECT_MOVE", "OBJECT", null, "127.0.0.1"),
                "Нельзя поместить папку в саму себя или в её подпапку"
        );
    }

    @Test
    void acceptsCurrentFrontendPayload() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID fileId = UUID.randomUUID();
        UUID destinationId = UUID.randomUUID();
        when(service.move(any())).thenReturn(new MoveObjectsResponse(List.of(new MoveItemResult(
                MoveObjectType.FILE,
                fileId,
                ObjectMoveStatus.MOVED
        ))));

        mockMvc.perform(post("/api/objects/move")
                        .requestAttr(AccessTokenFilter.AUTHENTICATED_USER_ID, userId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "items": [{"type": "FILE", "id": "%s"}],
                                  "targetFolderId": "%s"
                                }
                                """.formatted(fileId, destinationId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results[0].status").value("MOVED"))
                .andExpect(jsonPath("$.results[0].id").value(fileId.toString()));

        var command = forClass(MoveObjectsCommand.class);
        verify(service).move(command.capture());
        assertEquals(new MoveObjectsCommand(
                userId,
                List.of(new ObjectReference(MoveObjectType.FILE, fileId)),
                destinationId,
                "127.0.0.1"
        ), command.getValue());
    }

    @Test
    void acceptsMissingDestinationFolderAsRoot() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID fileId = UUID.randomUUID();
        when(service.move(any())).thenReturn(new MoveObjectsResponse(List.of(new MoveItemResult(
                MoveObjectType.FILE,
                fileId,
                ObjectMoveStatus.MOVED
        ))));

        mockMvc.perform(post("/api/objects/move")
                        .requestAttr(AccessTokenFilter.AUTHENTICATED_USER_ID, userId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "objects": [{"type": "FILE", "id": "%s"}]
                                }
                                """.formatted(fileId)))
                .andExpect(status().isOk());

        var command = forClass(MoveObjectsCommand.class);
        verify(service).move(command.capture());
        assertEquals(new MoveObjectsCommand(
                userId,
                List.of(new ObjectReference(MoveObjectType.FILE, fileId)),
                null,
                "127.0.0.1"
        ), command.getValue());
    }
}
