CREATE TABLE avatar_thumbnail (
    file_id uuid PRIMARY KEY REFERENCES stored_file(id),
    jpeg bytea NOT NULL
);
ALTER TABLE account ADD COLUMN avatar_file_id uuid REFERENCES avatar_thumbnail(file_id);
ALTER TABLE store ADD COLUMN avatar_file_id uuid REFERENCES avatar_thumbnail(file_id);
