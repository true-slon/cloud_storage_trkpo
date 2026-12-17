ALTER TABLE link_files_folders
    ADD CONSTRAINT uq_link_files_folders_file UNIQUE (file_id);
