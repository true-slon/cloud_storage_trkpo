CREATE TABLE dat_users (
    id UUID PRIMARY KEY,
    email VARCHAR(320) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    display_name VARCHAR(100) NOT NULL,
    storage_used_bytes BIGINT NOT NULL DEFAULT 0 CHECK (storage_used_bytes >= 0),
    storage_limit_bytes BIGINT NOT NULL DEFAULT 10737418240 CHECK (storage_limit_bytes > 0),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE UNIQUE INDEX ux_dat_users_email_lower ON dat_users (LOWER(email));

CREATE TABLE user_sessions (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES dat_users (id) ON DELETE CASCADE,
    token_hash VARCHAR(64) NOT NULL UNIQUE,
    ip_address VARCHAR(45),
    user_agent VARCHAR(512),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    last_activity_at TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    revoked_at TIMESTAMP WITH TIME ZONE,
    CONSTRAINT ck_user_sessions_expiry CHECK (expires_at > created_at)
);

CREATE INDEX ix_user_sessions_user_expiry ON user_sessions (user_id, expires_at);

CREATE TABLE folders (
    id UUID PRIMARY KEY,
    owner_user_id UUID NOT NULL REFERENCES dat_users (id) ON DELETE CASCADE,
    parent_folder_id UUID REFERENCES folders (id) ON DELETE CASCADE,
    name VARCHAR(255) NOT NULL,
    full_path VARCHAR(4096) NOT NULL,
    total_size_bytes BIGINT NOT NULL DEFAULT 0 CHECK (total_size_bytes >= 0),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE UNIQUE INDEX ux_folders_root_name
    ON folders (owner_user_id, name)
    WHERE parent_folder_id IS NULL;
CREATE UNIQUE INDEX ux_folders_child_name
    ON folders (owner_user_id, parent_folder_id, name)
    WHERE parent_folder_id IS NOT NULL;
CREATE INDEX ix_folders_parent ON folders (owner_user_id, parent_folder_id);

CREATE TABLE files (
    id UUID PRIMARY KEY,
    owner_user_id UUID NOT NULL REFERENCES dat_users (id) ON DELETE CASCADE,
    name VARCHAR(255) NOT NULL,
    mime_type VARCHAR(255) NOT NULL,
    size_bytes BIGINT NOT NULL CHECK (size_bytes >= 0),
    checksum_sha256 VARCHAR(64),
    storage_object_key VARCHAR(1024) NOT NULL UNIQUE,
    is_deleted BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX ix_files_owner_created ON files (owner_user_id, created_at);

CREATE TABLE link_files_folders (
    file_id UUID NOT NULL REFERENCES files (id) ON DELETE CASCADE,
    folder_id UUID NOT NULL REFERENCES folders (id) ON DELETE CASCADE,
    linked_at TIMESTAMP WITH TIME ZONE NOT NULL,
    PRIMARY KEY (file_id, folder_id)
);

CREATE INDEX ix_link_files_folders_folder ON link_files_folders (folder_id, file_id);

CREATE TABLE shared_links (
    id UUID PRIMARY KEY,
    owner_user_id UUID NOT NULL REFERENCES dat_users (id) ON DELETE CASCADE,
    file_id UUID REFERENCES files (id) ON DELETE CASCADE,
    folder_id UUID REFERENCES folders (id) ON DELETE CASCADE,
    token_hash VARCHAR(64) NOT NULL UNIQUE,
    permission_level VARCHAR(32) NOT NULL,
    password_hash VARCHAR(255),
    download_count BIGINT NOT NULL DEFAULT 0 CHECK (download_count >= 0),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at TIMESTAMP WITH TIME ZONE,
    CONSTRAINT ck_shared_links_single_target CHECK (
        (file_id IS NOT NULL AND folder_id IS NULL)
        OR (file_id IS NULL AND folder_id IS NOT NULL)
    )
);

CREATE INDEX ix_shared_links_owner ON shared_links (owner_user_id);
CREATE INDEX ix_shared_links_expiry ON shared_links (expires_at) WHERE expires_at IS NOT NULL;

CREATE TABLE trash_bin (
    id UUID PRIMARY KEY,
    owner_user_id UUID NOT NULL REFERENCES dat_users (id) ON DELETE CASCADE,
    file_id UUID REFERENCES files (id) ON DELETE CASCADE,
    folder_id UUID REFERENCES folders (id) ON DELETE CASCADE,
    original_path VARCHAR(4096) NOT NULL,
    deleted_at TIMESTAMP WITH TIME ZONE NOT NULL,
    auto_delete_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT ck_trash_bin_single_target CHECK (
        (file_id IS NOT NULL AND folder_id IS NULL)
        OR (file_id IS NULL AND folder_id IS NOT NULL)
    ),
    CONSTRAINT ck_trash_bin_auto_delete CHECK (auto_delete_at > deleted_at)
);

CREATE UNIQUE INDEX ux_trash_bin_file ON trash_bin (file_id) WHERE file_id IS NOT NULL;
CREATE UNIQUE INDEX ux_trash_bin_folder ON trash_bin (folder_id) WHERE folder_id IS NOT NULL;
CREATE INDEX ix_trash_bin_owner_expiry ON trash_bin (owner_user_id, auto_delete_at);

CREATE TABLE operation_log (
    id UUID PRIMARY KEY,
    user_id UUID REFERENCES dat_users (id) ON DELETE CASCADE,
    operation_type VARCHAR(64) NOT NULL,
    entity_type VARCHAR(32),
    entity_id UUID,
    result_status VARCHAR(16) NOT NULL,
    ip_address VARCHAR(45),
    error_message TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX ix_operation_log_user_created ON operation_log (user_id, created_at);
CREATE INDEX ix_operation_log_created ON operation_log (created_at);
