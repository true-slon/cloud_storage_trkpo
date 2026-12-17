package ru.trkpo.cloudstorage.application.download;

public class DownloadException extends RuntimeException {

    private final int status;
    private final String code;

    public DownloadException(int status, String code, String detail) {
        super(detail);
        this.status = status;
        this.code = code;
    }

    public int status() {
        return status;
    }

    public String code() {
        return code;
    }
}
