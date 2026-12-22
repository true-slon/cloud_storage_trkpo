package ru.trkpo.cloudstorage.application.preview;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.trkpo.cloudstorage.application.port.StoragePort;
import ru.trkpo.cloudstorage.application.port.StoragePortException;
import ru.trkpo.cloudstorage.application.storage.FileStorage;
import ru.trkpo.cloudstorage.persistence.entity.FileEntity;

import java.util.Locale;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class PreviewContentService {

    private static final Pattern BYTE_RANGE = Pattern.compile("bytes=(\\d*)-(\\d*)");

    private final FileStorage fileStorage;
    private final StoragePort storagePort;

    // Pin the file version until the storage stream is open, then release the row lock.
    @Transactional
    public PreviewContent open(UUID userId, UUID fileId, String rangeHeader) {
        FileEntity file = fileStorage.lockForPreview(fileId, userId)
                .orElseThrow(() -> new PreviewException(PreviewError.FILE_NOT_FOUND));
        String mimeType = file.getMimeType().toLowerCase(Locale.ROOT);

        String contentType;
        String storageKey;
        long totalLength;
        if (mimeType.startsWith("image/")) {
            contentType = "image/webp";
            storageKey = previewKey(file);
            totalLength = -1;
        } else if (mimeType.startsWith("video/")) {
            contentType = "video/webm";
            storageKey = previewKey(file);
            totalLength = -1;
        } else if (mimeType.startsWith("audio/")) {
            contentType = mimeType;
            storageKey = file.getStorageObjectKey();
            totalLength = file.getSizeBytes();
        } else if ("application/pdf".equals(mimeType)) {
            contentType = "application/pdf";
            storageKey = file.getStorageObjectKey();
            totalLength = file.getSizeBytes();
        } else if ("text/plain".equals(mimeType)) {
            contentType = "text/plain; charset=UTF-8";
            storageKey = file.getStorageObjectKey();
            totalLength = file.getSizeBytes();
        } else {
            throw new PreviewException(PreviewError.UNSUPPORTED_TYPE);
        }

        try {
            if (totalLength < 0) {
                totalLength = storagePort.size(storageKey);
            }
            ByteRange range = parseRange(rangeHeader, totalLength);
            return new PreviewContent(
                    range.partial()
                            ? storagePort.retrieveRange(storageKey, range.start(), range.length())
                            : storagePort.retrieve(storageKey),
                    contentType,
                    file.getName(),
                    range.length(),
                    totalLength,
                    range.start(),
                    range.partial()
            );
        } catch (StoragePortException exception) {
            throw new PreviewException(PreviewError.STORAGE_UNAVAILABLE, exception);
        }
    }

    private static String previewKey(FileEntity file) {
        return switch (file.getPreviewStatus()) {
            case PENDING -> throw new PreviewException(PreviewError.PREVIEW_NOT_READY);
            case FAILED -> throw new PreviewException(PreviewError.PREVIEW_GENERATION_FAILED);
            case UNSUPPORTED -> throw new PreviewException(PreviewError.UNSUPPORTED_TYPE);
            case READY -> {
                String key = file.getPreviewStorageKey();
                if (key == null || key.isBlank()) {
                    throw new PreviewException(PreviewError.PREVIEW_GENERATION_FAILED);
                }
                yield key;
            }
        };
    }

    private static ByteRange parseRange(String rangeHeader, long totalLength) {
        if (rangeHeader == null || rangeHeader.isBlank()) {
            return new ByteRange(0, totalLength, false);
        }
        Matcher matcher = BYTE_RANGE.matcher(rangeHeader.trim());
        if (!matcher.matches() || totalLength == 0) {
            throw new PreviewException(PreviewError.RANGE_NOT_SATISFIABLE, totalLength);
        }

        try {
            String first = matcher.group(1);
            String last = matcher.group(2);
            long start;
            long end;
            if (first.isEmpty()) {
                long suffixLength = Long.parseLong(last);
                if (suffixLength <= 0) {
                    throw new NumberFormatException();
                }
                start = Math.max(totalLength - suffixLength, 0);
                end = totalLength - 1;
            } else {
                start = Long.parseLong(first);
                end = last.isEmpty() ? totalLength - 1 : Long.parseLong(last);
                if (start >= totalLength || end < start) {
                    throw new NumberFormatException();
                }
                end = Math.min(end, totalLength - 1);
            }
            return new ByteRange(start, end - start + 1, true);
        } catch (NumberFormatException exception) {
            throw new PreviewException(PreviewError.RANGE_NOT_SATISFIABLE, totalLength);
        }
    }

    private record ByteRange(long start, long length, boolean partial) {
    }
}
