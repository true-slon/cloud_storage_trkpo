-- The name limit applies to a segment, not to the concatenated path.
ALTER TABLE folders ALTER COLUMN full_path TYPE TEXT;
ALTER TABLE trash_bin ALTER COLUMN original_path TYPE TEXT;
