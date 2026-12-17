-- Earlier versions could debit quota and remove the trash entry while leaving
-- the file row behind. Only retry confirmed purges with no remaining file entry.
WITH purged_files AS (
    DELETE FROM files f
    WHERE f.is_deleted
      AND NOT EXISTS (SELECT 1 FROM trash_bin t WHERE t.file_id = f.id)
      AND EXISTS (
          SELECT 1
          FROM operation_log o
          WHERE o.user_id = f.owner_user_id
            AND o.entity_id = f.id
            AND o.entity_type = 'FILE'
            AND o.operation_type = 'TRASH_PURGE'
            AND o.result_status = 'SUCCESS'
      )
    RETURNING f.id, f.storage_object_key
)
INSERT INTO pending_storage_cleanup (object_key, next_attempt_at)
SELECT keys.object_key, CURRENT_TIMESTAMP
FROM purged_files f
CROSS JOIN LATERAL (
    VALUES (f.storage_object_key),
           ('previews/' || f.id || '.webp'),
           ('previews/' || f.id || '.webm')
) AS keys(object_key)
ON CONFLICT (object_key) DO NOTHING;
