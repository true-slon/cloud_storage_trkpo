package ru.trkpo.cloudstorage.web.trash;

import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import ru.trkpo.cloudstorage.application.trash.MoveToTrashCommand;
import ru.trkpo.cloudstorage.application.trash.TrashHardDeleteService;
import ru.trkpo.cloudstorage.application.trash.TrashRecoveryService;
import ru.trkpo.cloudstorage.application.trash.TrashService;
import ru.trkpo.cloudstorage.web.security.AccessTokenFilter;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TrashControllerTest {

    @Mock
    private TrashService trashService;
    @Mock
    private TrashRecoveryService trashRecoveryService;
    @Mock
    private TrashHardDeleteService trashHardDeleteService;
    @Mock
    private HttpServletRequest request;

    private TrashController trashController;

    @BeforeEach
    void setUp() {
        trashController = new TrashController(
                trashService,
                trashRecoveryService,
                trashHardDeleteService
        );
    }

    @Test
    void deletesFileUsingItsId() {
        UUID userId = UUID.randomUUID();
        UUID fileId = UUID.randomUUID();
        when(request.getAttribute(AccessTokenFilter.AUTHENTICATED_USER_ID)).thenReturn(userId);

        trashController.deleteFile(fileId, request);

        ArgumentCaptor<MoveToTrashCommand> command = ArgumentCaptor.forClass(MoveToTrashCommand.class);
        verify(trashService).moveToTrash(command.capture());
        assertEquals(userId, command.getValue().userId());
        assertEquals(List.of(fileId), command.getValue().fileIds());
        assertEquals(List.of(), command.getValue().folderIds());
    }

    @Test
    void deletesFolderUsingItsId() {
        UUID userId = UUID.randomUUID();
        UUID folderId = UUID.randomUUID();
        when(request.getAttribute(AccessTokenFilter.AUTHENTICATED_USER_ID)).thenReturn(userId);

        trashController.deleteFolder(folderId, request);

        ArgumentCaptor<MoveToTrashCommand> command = ArgumentCaptor.forClass(MoveToTrashCommand.class);
        verify(trashService).moveToTrash(command.capture());
        assertEquals(userId, command.getValue().userId());
        assertEquals(List.of(), command.getValue().fileIds());
        assertEquals(List.of(folderId), command.getValue().folderIds());
    }
}
