ALTER TABLE folders
    ADD COLUMN is_deleted BOOLEAN NOT NULL DEFAULT FALSE;

DROP INDEX ux_folders_root_name;
DROP INDEX ux_folders_child_name;

CREATE UNIQUE INDEX ux_folders_root_name
    ON folders (owner_user_id, LOWER(BTRIM(name)))
    WHERE parent_folder_id IS NULL AND is_deleted = FALSE;
CREATE UNIQUE INDEX ux_folders_child_name
    ON folders (owner_user_id, parent_folder_id, LOWER(BTRIM(name)))
    WHERE parent_folder_id IS NOT NULL AND is_deleted = FALSE;
