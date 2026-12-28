package ru.trkpo.cloudstorage.application.download;

import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Keep even the last entry available while earlier entries are streamed. */
@Component
public class ArchiveReads {
    private final Map<String, Integer> readers = new HashMap<>();

    public synchronized boolean contains(String key) {
        return readers.containsKey(key);
    }

    synchronized Archive retain(List<DownloadService.ArchiveEntry> entries) {
        var archive = new Archive(List.copyOf(entries));
        for (var entry : entries) {
            if (entry.storageKey() != null) {
                readers.merge(entry.storageKey(), 1, Integer::sum);
            }
        }
        return archive;
    }

    public final class Archive implements DownloadService.Download, AutoCloseable {
        private final List<DownloadService.ArchiveEntry> entries;
        private boolean closed;

        private Archive(List<DownloadService.ArchiveEntry> entries) {
            this.entries = entries;
        }

        public List<DownloadService.ArchiveEntry> entries() {
            return entries;
        }

        @Override
        public void close() {
            synchronized (ArchiveReads.this) {
                if (closed) return;
                closed = true;
                for (var entry : entries) {
                    if (entry.storageKey() != null) {
                        readers.computeIfPresent(entry.storageKey(), (key, n) -> n == 1 ? null : n - 1);
                    }
                }
            }
        }
    }
}
