package ru.trkpo.cloudstorage.application.trash;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import ru.trkpo.cloudstorage.application.audit.OperationLogService;
import ru.trkpo.cloudstorage.application.port.ClockPort;
import ru.trkpo.cloudstorage.application.storage.FileStorage;
import ru.trkpo.cloudstorage.application.storage.FolderListingStorage;
import ru.trkpo.cloudstorage.application.storage.FolderStorage;
import ru.trkpo.cloudstorage.application.storage.TrashStorage;
import ru.trkpo.cloudstorage.application.storage.UserStorage;
import ru.trkpo.cloudstorage.persistence.entity.FileEntity;
import ru.trkpo.cloudstorage.persistence.entity.FolderEntity;
import ru.trkpo.cloudstorage.persistence.entity.UserEntity;
import ru.trkpo.cloudstorage.persistence.repository.FileFolderLinkRepository;
import ru.trkpo.cloudstorage.persistence.repository.FileRepository;
import ru.trkpo.cloudstorage.persistence.repository.FolderRepository;
import ru.trkpo.cloudstorage.persistence.repository.TrashEntryRepository;
import ru.trkpo.cloudstorage.persistence.repository.UserRepository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TrashServiceTest {

    @Mock
    private FileRepository fileRepository;
    @Mock
    private FolderRepository folderRepository;
    @Mock
    private FileFolderLinkRepository fileFolderLinkRepository;
    @Mock
    private TrashEntryRepository trashEntryRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private ClockPort clock;
    @Mock
    private FolderListingStorage listings;
    @Mock
    private OperationLogService operationLogService;

    private TrashService trashService;

    @BeforeEach
    void setUp() {
        trashService = new TrashService(
                new FileStorage(fileRepository, fileFolderLinkRepository),
                new FolderStorage(folderRepository, fileRepository),
                new TrashStorage(trashEntryRepository),
                new UserStorage(userRepository),
                clock,
                listings,
                operationLogService
        );
    }

    @Test
    void refusesToDeleteFileAlreadyInTrash() {
        UUID userId = UUID.randomUUID();
        UUID fileId = UUID.randomUUID();
        FileEntity file = org.mockito.Mockito.mock(FileEntity.class);
        UserEntity owner = org.mockito.Mockito.mock(UserEntity.class);
        when(fileRepository.findByIdIn(List.of(fileId))).thenReturn(List.of(file));
        when(file.getOwner()).thenReturn(owner);
        when(owner.getId()).thenReturn(userId);
        when(file.isDeleted()).thenReturn(true);

        TrashException exception = assertThrows(
                TrashException.class,
                () -> trashService.moveToTrash(command(userId, List.of(fileId), List.of()))
        );

        assertObjectNotFound(exception);
        verify(fileRepository, never()).markDeleted(any(), anyCollection());
    }

    @Test
    void refusesToDeleteFolderAlreadyInTrash() {
        UUID userId = UUID.randomUUID();
        UUID folderId = UUID.randomUUID();
        FolderEntity folder = org.mockito.Mockito.mock(FolderEntity.class);
        UserEntity owner = org.mockito.Mockito.mock(UserEntity.class);
        when(folderRepository.findAllById(List.of(folderId))).thenReturn(List.of(folder));
        when(folder.getOwner()).thenReturn(owner);
        when(owner.getId()).thenReturn(userId);
        when(folder.isDeleted()).thenReturn(true);

        TrashException exception = assertThrows(
                TrashException.class,
                () -> trashService.moveToTrash(command(userId, List.of(), List.of(folderId)))
        );

        assertObjectNotFound(exception);
        verify(folderRepository, never()).markDeleted(any(), anyList());
    }

    @Test
    void rejectsFileDeletedBetweenLookupAndUpdate() {
        UUID userId = UUID.randomUUID();
        UUID fileId = UUID.randomUUID();
        FileEntity file = org.mockito.Mockito.mock(FileEntity.class);
        UserEntity owner = org.mockito.Mockito.mock(UserEntity.class);
        when(fileRepository.findByIdIn(List.of(fileId))).thenReturn(List.of(file));
        when(file.getId()).thenReturn(fileId);
        when(file.getOwner()).thenReturn(owner);
        when(owner.getId()).thenReturn(userId);
        when(clock.now()).thenReturn(Instant.EPOCH);
        when(fileRepository.markDeleted(eq(userId), anyCollection())).thenReturn(0);

        TrashException exception = assertThrows(
                TrashException.class,
                () -> trashService.moveToTrash(command(userId, List.of(fileId), List.of()))
        );

        assertObjectNotFound(exception);
        verify(trashEntryRepository, never()).saveAll(any());
    }

    @Test
    void rejectsFolderDeletedBetweenLookupAndUpdate() {
        UUID userId = UUID.randomUUID();
        UUID folderId = UUID.randomUUID();
        FolderEntity folder = org.mockito.Mockito.mock(FolderEntity.class);
        UserEntity owner = org.mockito.Mockito.mock(UserEntity.class);
        when(folderRepository.findAllById(List.of(folderId))).thenReturn(List.of(folder));
        when(folder.getId()).thenReturn(folderId);
        when(folder.getOwner()).thenReturn(owner);
        when(owner.getId()).thenReturn(userId);
        when(clock.now()).thenReturn(Instant.EPOCH);
        when(folderRepository.findActiveSubtreeIds(userId, folderId)).thenReturn(List.of(folderId));
        when(folderRepository.markDeleted(userId, List.of(folderId))).thenReturn(0);

        TrashException exception = assertThrows(
                TrashException.class,
                () -> trashService.moveToTrash(command(userId, List.of(), List.of(folderId)))
        );

        assertObjectNotFound(exception);
        verify(trashEntryRepository, never()).saveAll(any());
    }

    private static MoveToTrashCommand command(UUID userId, List<UUID> fileIds, List<UUID> folderIds) {
        return new MoveToTrashCommand(userId, fileIds, folderIds, "127.0.0.1");
    }

    private static void assertObjectNotFound(TrashException exception) {
        assertEquals(TrashError.OBJECT_NOT_FOUND, exception.getError());
        assertEquals("Объект не найден. Возможно, он был удалён", exception.getError().detail());
    }
}
