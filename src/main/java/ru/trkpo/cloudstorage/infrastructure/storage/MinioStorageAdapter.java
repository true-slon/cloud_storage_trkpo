package ru.trkpo.cloudstorage.infrastructure.storage;

import io.minio.GetObjectArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.RemoveObjectArgs;
import io.minio.StatObjectArgs;
import io.minio.errors.ErrorResponseException;
import io.minio.errors.InsufficientDataException;
import io.minio.errors.InternalException;
import io.minio.errors.InvalidResponseException;
import io.minio.errors.ServerException;
import io.minio.errors.XmlParserException;
import org.springframework.stereotype.Component;
import ru.trkpo.cloudstorage.application.port.StoragePort;
import ru.trkpo.cloudstorage.application.port.StoragePortException;
import ru.trkpo.cloudstorage.infrastructure.config.MinioProperties;

import java.io.IOException;
import java.io.InputStream;
import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;
import java.util.Objects;

@Component
public class MinioStorageAdapter implements StoragePort {

    private final MinioClient client;
    private final MinioProperties properties;
    private final ActiveStorageReadRegistry readRegistry;

    public MinioStorageAdapter(
            MinioClient client,
            MinioProperties properties,
            ActiveStorageReadRegistry readRegistry
    ) {
        this.client = client;
        this.properties = properties;
        this.readRegistry = readRegistry;
    }

    @Override
    public void store(String key, InputStream content, long contentLength, String contentType) {
        requireKey(key);
        Objects.requireNonNull(content, "content must not be null");
        Objects.requireNonNull(contentType, "contentType must not be null");
        if (contentLength < 0) {
            throw new IllegalArgumentException("contentLength must not be negative");
        }

        try {
            client.putObject(PutObjectArgs.builder()
                    .bucket(properties.bucket())
                    .object(key)
                    .stream(content, contentLength, -1)
                    .contentType(contentType)
                    .build());
        } catch (ErrorResponseException | InsufficientDataException | InternalException
                 | InvalidKeyException | InvalidResponseException | IOException
                 | NoSuchAlgorithmException | ServerException | XmlParserException e) {
            throw failure("store", key, e);
        }
    }

    @Override
    public InputStream retrieve(String key) {
        requireKey(key);
        return readRegistry.open(key, () -> openObject(key));
    }

    private InputStream openObject(String key) {
        try {
            return client.getObject(GetObjectArgs.builder()
                    .bucket(properties.bucket())
                    .object(key)
                    .build());
        } catch (ErrorResponseException | InsufficientDataException | InternalException
                 | InvalidKeyException | InvalidResponseException | IOException
                 | NoSuchAlgorithmException | ServerException | XmlParserException e) {
            throw failure("retrieve", key, e);
        }
    }

    @Override
    public InputStream retrieveRange(String key, long offset, long length) {
        requireKey(key);
        if (offset < 0 || length < 1) {
            throw new IllegalArgumentException("offset must be non-negative and length must be positive");
        }
        return readRegistry.open(key, () -> openRange(key, offset, length));
    }

    private InputStream openRange(String key, long offset, long length) {
        try {
            return client.getObject(GetObjectArgs.builder()
                    .bucket(properties.bucket())
                    .object(key)
                    .offset(offset)
                    .length(length)
                    .build());
        } catch (ErrorResponseException | InsufficientDataException | InternalException
                 | InvalidKeyException | InvalidResponseException | IOException
                 | NoSuchAlgorithmException | ServerException | XmlParserException e) {
            throw failure("retrieve range from", key, e);
        }
    }

    @Override
    public long size(String key) {
        requireKey(key);
        try {
            return client.statObject(StatObjectArgs.builder()
                    .bucket(properties.bucket())
                    .object(key)
                    .build()).size();
        } catch (ErrorResponseException | InsufficientDataException | InternalException
                 | InvalidKeyException | InvalidResponseException | IOException
                 | NoSuchAlgorithmException | ServerException | XmlParserException e) {
            throw failure("get size of", key, e);
        }
    }

    @Override
    public void delete(String key) {
        requireKey(key);
        readRegistry.deleteWhenIdle(key, () -> deleteObject(key));
    }

    private void deleteObject(String key) {
        try {
            client.removeObject(RemoveObjectArgs.builder()
                    .bucket(properties.bucket())
                    .object(key)
                    .build());
        } catch (ErrorResponseException | InsufficientDataException | InternalException
                 | InvalidKeyException | InvalidResponseException | IOException
                 | NoSuchAlgorithmException | ServerException | XmlParserException e) {
            throw failure("delete", key, e);
        }
    }

    @Override
    public boolean exists(String key) {
        requireKey(key);
        try {
            client.statObject(StatObjectArgs.builder()
                    .bucket(properties.bucket())
                    .object(key)
                    .build());
            return true;
        } catch (ErrorResponseException e) {
            String code = e.errorResponse() == null ? null : e.errorResponse().code();
            if ("NoSuchKey".equals(code) || "NoSuchObject".equals(code)) {
                return false;
            }
            throw failure("check existence of", key, e);
        } catch (InsufficientDataException | InternalException | InvalidKeyException
                 | InvalidResponseException | IOException | NoSuchAlgorithmException
                 | ServerException | XmlParserException e) {
            throw failure("check existence of", key, e);
        }
    }

    private static void requireKey(String key) {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("key must not be blank");
        }
    }

    private static StoragePortException failure(String operation, String key, Exception cause) {
        return new StoragePortException(
                "Could not " + operation + " object '" + key + "' in MinIO",
                cause
        );
    }
}
