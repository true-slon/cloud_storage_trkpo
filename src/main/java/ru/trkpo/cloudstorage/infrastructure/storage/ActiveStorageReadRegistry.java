package ru.trkpo.cloudstorage.infrastructure.storage;

import org.springframework.stereotype.Component;
import ru.trkpo.cloudstorage.application.port.StoragePortException;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

@Component
public class ActiveStorageReadRegistry {

    private final ConcurrentMap<String, ReadState> states = new ConcurrentHashMap<>();

    public InputStream open(String key, Supplier<InputStream> streamSupplier) {
        ReadState state = acquire(key);
        try {
            synchronized (state) {
                if (state.deleting || state.deleted) {
                    throw new StoragePortException("Object '" + key + "' is being deleted");
                }
                InputStream stream = Objects.requireNonNull(streamSupplier.get());
                state.activeReaders++;
                return trackedStream(key, state, stream);
            }
        } catch (RuntimeException | Error exception) {
            release(key, state);
            throw exception;
        }
    }

    public void deleteWhenIdle(String key, Runnable deletion) {
        ReadState state = acquire(key);
        boolean ownsDeletion = false;
        try {
            synchronized (state) {
                while (state.deleting) {
                    waitForReaders(state, key);
                }
                if (state.deleted) {
                    return;
                }
                state.deleting = true;
                ownsDeletion = true;
                while (state.activeReaders > 0) {
                    waitForReaders(state, key);
                }
            }
            deletion.run();
            synchronized (state) {
                state.deleted = true;
            }
        } finally {
            synchronized (state) {
                if (ownsDeletion) {
                    state.deleting = false;
                }
                state.notifyAll();
            }
            release(key, state);
        }
    }

    private InputStream trackedStream(String key, ReadState state, InputStream stream) {
        AtomicBoolean closed = new AtomicBoolean();
        return new FilterInputStream(stream) {
            @Override
            public void close() throws IOException {
                if (!closed.compareAndSet(false, true)) {
                    return;
                }
                try {
                    super.close();
                } finally {
                    synchronized (state) {
                        state.activeReaders--;
                        state.notifyAll();
                    }
                    release(key, state);
                }
            }
        };
    }

    private ReadState acquire(String key) {
        return states.compute(key, (ignored, current) -> {
            ReadState state = current == null ? new ReadState() : current;
            state.references++;
            return state;
        });
    }

    private void release(String key, ReadState state) {
        states.computeIfPresent(key, (ignored, current) -> {
            if (current != state) {
                return current;
            }
            synchronized (state) {
                state.references--;
                return state.references == 0 && state.activeReaders == 0 && !state.deleting
                        ? null
                        : state;
            }
        });
    }

    private static void waitForReaders(ReadState state, String key) {
        try {
            state.wait();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new StoragePortException(
                    "Interrupted while waiting for active reads of object '" + key + "'",
                    exception
            );
        }
    }

    private static final class ReadState {
        private int references;
        private int activeReaders;
        private boolean deleting;
        private boolean deleted;
    }
}
