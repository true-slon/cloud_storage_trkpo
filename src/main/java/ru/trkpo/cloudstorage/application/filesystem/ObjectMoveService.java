package ru.trkpo.cloudstorage.application.filesystem;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.trkpo.cloudstorage.application.audit.OperationContext;
import ru.trkpo.cloudstorage.application.audit.OperationLogService;

import java.util.ArrayList;

@Service
public class ObjectMoveService {

    private final ObjectMoveItemService itemService;
    private final OperationLogService operationLogService;

    public ObjectMoveService(ObjectMoveItemService itemService, OperationLogService operationLogService) {
        this.itemService = itemService;
        this.operationLogService = operationLogService;
    }

    @Transactional
    public MoveObjectsResponse move(MoveObjectsCommand command) {
        var results = new ArrayList<MoveItemResult>(command.objects().size());
        for (ObjectReference object : command.objects()) {
            ObjectMoveStatus status = itemService.move(
                    command.userId(),
                    object,
                    command.destinationFolderId(),
                    command.ipAddress()
            );
            var context = new OperationContext(
                    command.userId(),
                    "OBJECT_MOVE",
                    object.type().name(),
                    object.id(),
                    command.ipAddress()
            );
            if (status == ObjectMoveStatus.CONFLICT) {
                operationLogService.recordFailure(context, "Обнаружен конфликт имён; требуется решение пользователя");
            } else if (status == ObjectMoveStatus.SKIPPED) {
                operationLogService.recordFailure(context, "Перемещение пропущено пользователем");
            } else {
                operationLogService.recordSuccess(context);
            }
            results.add(new MoveItemResult(object.type(), object.id(), status));
        }
        return new MoveObjectsResponse(results);
    }
}
