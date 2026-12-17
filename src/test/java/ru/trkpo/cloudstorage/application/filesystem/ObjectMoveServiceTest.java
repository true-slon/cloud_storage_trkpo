package ru.trkpo.cloudstorage.application.filesystem;

import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import ru.trkpo.cloudstorage.application.audit.OperationLogService;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ObjectMoveServiceTest {

    private final ObjectMoveItemService itemService = mock(ObjectMoveItemService.class);
    private final OperationLogService operationLogService = mock(OperationLogService.class);
    private final ObjectMoveService service = new ObjectMoveService(
            org.mockito.Mockito.mock(ru.trkpo.cloudstorage.persistence.repository.UserRepository.class),
            itemService,
            operationLogService
    );
    private final UUID userId = UUID.randomUUID();
    private final UUID destinationId = UUID.randomUUID();
    private static final String IP_ADDRESS = "127.0.0.1";

    @Test
    void rollsBackWholeBatchWhenAnItemIsInvalid() {
        ObjectReference first = new ObjectReference(MoveObjectType.FILE, UUID.randomUUID());
        ObjectReference second = new ObjectReference(MoveObjectType.FOLDER, UUID.randomUUID());
        when(itemService.move(userId, first, destinationId, IP_ADDRESS)).thenReturn(ObjectMoveStatus.MOVED);
        when(itemService.move(userId, second, destinationId, IP_ADDRESS))
                .thenThrow(new ObjectMoveException(ObjectMoveError.OBJECT_NOT_FOUND));
        var transactionManager = new RecordingTransactionManager();
        ObjectMoveService transactionalService = proxy(transactionManager);

        assertThrows(ObjectMoveException.class, () -> transactionalService.move(command(first, second)));

        assertEquals(1, transactionManager.started);
        assertEquals(0, transactionManager.committed);
        assertEquals(1, transactionManager.rolledBack);
        verify(itemService).move(userId, first, destinationId, IP_ADDRESS);
        verify(itemService).move(userId, second, destinationId, IP_ADDRESS);
        verify(operationLogService).recordSuccess(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void rollsBackWholeBatchWhenPersistenceFails() {
        ObjectReference first = new ObjectReference(MoveObjectType.FILE, UUID.randomUUID());
        ObjectReference second = new ObjectReference(MoveObjectType.FILE, UUID.randomUUID());
        when(itemService.move(userId, first, destinationId, IP_ADDRESS)).thenReturn(ObjectMoveStatus.MOVED);
        when(itemService.move(userId, second, destinationId, IP_ADDRESS))
                .thenThrow(new DataIntegrityViolationException("database constraint"));
        var transactionManager = new RecordingTransactionManager();
        ObjectMoveService transactionalService = proxy(transactionManager);

        assertThrows(DataIntegrityViolationException.class, () -> transactionalService.move(command(first, second)));

        assertEquals(1, transactionManager.started);
        assertEquals(0, transactionManager.committed);
        assertEquals(1, transactionManager.rolledBack);
        verify(itemService).move(userId, first, destinationId, IP_ADDRESS);
        verify(itemService).move(userId, second, destinationId, IP_ADDRESS);
    }

    @Test
    void returnsResultsForAllItemsOnSuccessWithinOneTransaction() {
        ObjectReference file = new ObjectReference(MoveObjectType.FILE, UUID.randomUUID());
        ObjectReference folder = new ObjectReference(MoveObjectType.FOLDER, UUID.randomUUID());
        when(itemService.move(userId, file, destinationId, IP_ADDRESS)).thenReturn(ObjectMoveStatus.MOVED);
        when(itemService.move(userId, folder, destinationId, IP_ADDRESS)).thenReturn(ObjectMoveStatus.UNCHANGED);
        var transactionManager = new RecordingTransactionManager();
        ObjectMoveService transactionalService = proxy(transactionManager);

        MoveObjectsResponse response = transactionalService.move(command(file, folder));

        assertEquals(List.of(
                new MoveItemResult(MoveObjectType.FILE, file.id(), ObjectMoveStatus.MOVED),
                new MoveItemResult(MoveObjectType.FOLDER, folder.id(), ObjectMoveStatus.UNCHANGED)
        ), response.results());
        assertEquals(1, transactionManager.started);
        assertEquals(1, transactionManager.committed);
        assertEquals(0, transactionManager.rolledBack);
        verify(operationLogService, never()).recordFailureInCurrentTransaction(
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.anyString()
        );
    }

    @Test
    void keepsPerObjectConflictDecisionsIndependentWithinOneBatch() {
        ObjectReference replace = new ObjectReference(
                MoveObjectType.FILE, UUID.randomUUID(), MoveConflictResolution.REPLACE, null
        );
        ObjectReference skip = new ObjectReference(
                MoveObjectType.FILE, UUID.randomUUID(), MoveConflictResolution.SKIP, null
        );
        ObjectReference rename = new ObjectReference(
                MoveObjectType.FOLDER, UUID.randomUUID(), MoveConflictResolution.RENAME, "renamed"
        );
        ObjectReference noConflict = new ObjectReference(MoveObjectType.FILE, UUID.randomUUID());
        when(itemService.move(userId, replace, destinationId, IP_ADDRESS)).thenReturn(ObjectMoveStatus.CONFLICT);
        when(itemService.move(userId, skip, destinationId, IP_ADDRESS)).thenReturn(ObjectMoveStatus.SKIPPED);
        when(itemService.move(userId, rename, destinationId, IP_ADDRESS)).thenReturn(ObjectMoveStatus.MOVED);
        when(itemService.move(userId, noConflict, destinationId, IP_ADDRESS)).thenReturn(ObjectMoveStatus.MOVED);

        var transactionManager = new RecordingTransactionManager();
        ObjectMoveService transactionalService = proxy(transactionManager);
        MoveObjectsResponse response = transactionalService.move(command(replace, skip, rename, noConflict));

        assertEquals(List.of(
                new MoveItemResult(MoveObjectType.FILE, replace.id(), ObjectMoveStatus.CONFLICT),
                new MoveItemResult(MoveObjectType.FILE, skip.id(), ObjectMoveStatus.SKIPPED),
                new MoveItemResult(MoveObjectType.FOLDER, rename.id(), ObjectMoveStatus.MOVED),
                new MoveItemResult(MoveObjectType.FILE, noConflict.id(), ObjectMoveStatus.MOVED)
        ), response.results());
        verify(itemService, times(4)).move(
                eq(userId),
                org.mockito.ArgumentMatchers.any(),
                eq(destinationId),
                eq(IP_ADDRESS)
        );
        verify(operationLogService, times(2)).recordFailureInCurrentTransaction(
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.anyString()
        );
        assertEquals(1, transactionManager.started);
        assertEquals(1, transactionManager.committed);
        assertEquals(0, transactionManager.rolledBack);
    }

    private MoveObjectsCommand command(ObjectReference... objects) {
        return new MoveObjectsCommand(userId, List.of(objects), destinationId, IP_ADDRESS);
    }

    private ObjectMoveService proxy(RecordingTransactionManager transactionManager) {
        var proxyFactory = new ProxyFactory(service);
        proxyFactory.setProxyTargetClass(true);
        proxyFactory.addAdvice(new TransactionInterceptor(
                transactionManager,
                new AnnotationTransactionAttributeSource()
        ));
        return (ObjectMoveService) proxyFactory.getProxy();
    }

    private static class RecordingTransactionManager extends AbstractPlatformTransactionManager {

        private int started;
        private int committed;
        private int rolledBack;

        @Override
        protected Object doGetTransaction() {
            return new Object();
        }

        @Override
        protected void doBegin(Object transaction, TransactionDefinition definition) {
            started++;
        }

        @Override
        protected void doCommit(DefaultTransactionStatus status) {
            committed++;
        }

        @Override
        protected void doRollback(DefaultTransactionStatus status) {
            rolledBack++;
        }
    }
}
