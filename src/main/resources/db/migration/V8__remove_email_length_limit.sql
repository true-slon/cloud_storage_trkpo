DROP INDEX ux_dat_users_email_lower;

ALTER TABLE dat_users
    ALTER COLUMN email TYPE TEXT,
    ALTER COLUMN display_name TYPE TEXT;

-- The source database encoding and the target UTF-8 encoding are fixed.
CREATE FUNCTION email_index_key(email TEXT) RETURNS BYTEA
    LANGUAGE SQL IMMUTABLE STRICT
    RETURN SHA256(CONVERT_TO(LOWER(email), 'UTF8'));

CREATE UNIQUE INDEX ux_dat_users_email_lower ON dat_users (email_index_key(email));
