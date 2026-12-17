package ru.trkpo.cloudstorage.application.preview;

import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class FilePreviewGenerationListener {

    private final FilePreviewGenerationService previewGenerationService;

    public FilePreviewGenerationListener(FilePreviewGenerationService previewGenerationService) {
        this.previewGenerationService = previewGenerationService;
    }

    @Async("previewTaskExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onFileUploaded(FileUploadedEvent event) {
        previewGenerationService.generate(event.fileId(), event.storageKey());
    }
}
