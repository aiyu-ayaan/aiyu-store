-- The repository is not public: its name is never shown, and the store hosts the files.
ALTER TABLE apps ADD COLUMN private INTEGER NOT NULL DEFAULT 0;
