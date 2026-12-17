package ru.trkpo.cloudstorage.application.port;

import java.io.InputStream;

public interface StoragePort {

    void store(String key, InputStream content, long contentLength, String contentType);

    /**
     * The caller owns and must close the returned stream.
     */
    InputStream retrieve(String key);

    InputStream retrieveRange(String key, long offset, long length);

    long size(String key);

    void delete(String key);

    boolean exists(String key);
}
