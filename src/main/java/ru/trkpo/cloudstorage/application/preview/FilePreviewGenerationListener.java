package ru.trkpo.cloudstorage.application.preview;

import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
@RequiredArgsConstructor
public class FilePreviewGenerationListener {

    private final FilePreviewGenerationService previewGenerationService;

    @Async("previewTaskExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onFileUploaded(FileUploadedEvent event) {
        previewGenerationService.generate(event.fileId(), event.storageKey());
    }
}
