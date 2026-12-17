package ru.trkpo.cloudstorage.infrastructure.testing;

import ru.trkpo.cloudstorage.application.port.StoragePort;
import ru.trkpo.cloudstorage.application.port.StoragePortException;
import ru.trkpo.cloudstorage.infrastructure.storage.ActiveStorageReadRegistry;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

public class InMemoryStorageAdapter implements StoragePort {

    private final ConcurrentMap<String, StoredObject> objects = new ConcurrentHashMap<>();
    private final ActiveStorageReadRegistry readRegistry = new ActiveStorageReadRegistry();

    @Override
    public void store(String key, InputStream content, long contentLength, String contentType) {
        requireKey(key);
        Objects.requireNonNull(content, "content must not be null");
        Objects.requireNonNull(contentType, "contentType must not be null");
        if (contentLength < 0) {
            throw new IllegalArgumentException("contentLength must not be negative");
        }

        try {
            byte[] bytes = content.readAllBytes();
            if (bytes.length != contentLength) {
                throw new StoragePortException(
                        "Content length did not match for object '" + key + "'"
                );
            }
            objects.put(key, new StoredObject(bytes));
        } catch (IOException e) {
            throw new StoragePortException("Could not read object content for '" + key + "'", e);
        }
    }

    @Override
    public InputStream retrieve(String key) {
        requireKey(key);
        return readRegistry.open(key, () -> {
            StoredObject storedObject = objects.get(key);
            if (storedObject == null) {
                throw new StoragePortException("Object '" + key + "' does not exist");
            }
            return new ByteArrayInputStream(storedObject.content());
        });
    }

    @Override
    public InputStream retrieveRange(String key, long offset, long length) {
        requireKey(key);
        return readRegistry.open(key, () -> openRange(key, offset, length));
    }

    private InputStream openRange(String key, long offset, long length) {
        StoredObject storedObject = objects.get(key);
        if (storedObject == null) {
            throw new StoragePortException("Object '" + key + "' does not exist");
        }
        byte[] content = storedObject.content();
        if (offset < 0 || length < 1 || offset > content.length || length > content.length - offset) {
            throw new IllegalArgumentException("Requested range is outside the object");
        }
        return new ByteArrayInputStream(
                content,
                Math.toIntExact(offset),
                Math.toIntExact(length)
        );
    }

    @Override
    public long size(String key) {
        requireKey(key);
        StoredObject storedObject = objects.get(key);
        if (storedObject == null) {
            throw new StoragePortException("Object '" + key + "' does not exist");
        }
        return storedObject.content().length;
    }

    @Override
    public void delete(String key) {
        requireKey(key);
        readRegistry.deleteWhenIdle(key, () -> objects.remove(key));
    }

    @Override
    public boolean exists(String key) {
        requireKey(key);
        return objects.containsKey(key);
    }

    private static void requireKey(String key) {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("key must not be blank");
        }
    }

    private record StoredObject(byte[] content) {
    }
}
