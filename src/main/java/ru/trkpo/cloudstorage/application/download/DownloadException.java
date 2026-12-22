package ru.trkpo.cloudstorage.application.download;

import lombok.Getter;
import lombok.experimental.Accessors;

@Getter
@Accessors(fluent = true)
public class DownloadException extends RuntimeException {

    private final int status;
    private final String code;

    public DownloadException(int status, String code, String detail) {
        super(detail);
        this.status = status;
        this.code = code;
    }
}
