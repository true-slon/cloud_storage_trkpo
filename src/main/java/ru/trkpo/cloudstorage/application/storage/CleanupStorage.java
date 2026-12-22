package ru.trkpo.cloudstorage.application.storage;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

@Component
@RequiredArgsConstructor
public class CleanupStorage {

    private final JdbcTemplate jdbc;

    public void enqueue(String key) {
        jdbc.update("""
                INSERT INTO pending_storage_cleanup (object_key, next_attempt_at)
                VALUES (?, CURRENT_TIMESTAMP)
                ON CONFLICT (object_key) DO NOTHING
                """, key);
    }

    public List<String> dueAt(Instant now) {
        return jdbc.queryForList("""
                SELECT object_key FROM pending_storage_cleanup
                WHERE next_attempt_at <= ?
                ORDER BY next_attempt_at, object_key
                LIMIT 100
                """, String.class, Timestamp.from(now));
    }

    public void reschedule(String key, Instant nextAttempt) {
        jdbc.update("UPDATE pending_storage_cleanup SET next_attempt_at = ? WHERE object_key = ?",
                Timestamp.from(nextAttempt), key);
    }

    public void complete(String key) {
        jdbc.update("DELETE FROM pending_storage_cleanup WHERE object_key = ?", key);
    }
}
