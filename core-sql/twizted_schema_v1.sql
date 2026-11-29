PRAGMA foreign_keys = ON;
BEGIN TRANSACTION;

CREATE TABLE IF NOT EXISTS schema_migrations (version INTEGER PRIMARY KEY, applied_at INTEGER NOT NULL);
INSERT OR IGNORE INTO schema_migrations (version, applied_at) VALUES (1, strftime('%s', 'now'));

CREATE TABLE IF NOT EXISTS studio_settings (key TEXT PRIMARY KEY, value TEXT NOT NULL);
INSERT OR IGNORE INTO studio_settings (key, value) VALUES ('air_gap_mode', '1'), ('default_trim_size', '6x9');

CREATE TABLE IF NOT EXISTS studio_characters (
    id TEXT PRIMARY KEY, name TEXT NOT NULL, aliases TEXT DEFAULT '',
    personality_profile TEXT DEFAULT '', voice_and_speech TEXT DEFAULT '',
    tags_json TEXT NOT NULL DEFAULT '[]', created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS books (
    id TEXT PRIMARY KEY, title TEXT NOT NULL, genre TEXT DEFAULT '', tone TEXT DEFAULT '',
    target_chapters INTEGER NOT NULL DEFAULT 20, premise TEXT DEFAULT '', world_rules_summary TEXT DEFAULT '',
    active_version_tier TEXT NOT NULL DEFAULT 'original', created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS book_character_links (
    id TEXT PRIMARY KEY, book_id TEXT NOT NULL REFERENCES books(id) ON DELETE CASCADE,
    character_id TEXT NOT NULL REFERENCES studio_characters(id) ON DELETE RESTRICT,
    book_role TEXT NOT NULL DEFAULT 'Supporting', sync_mode TEXT NOT NULL DEFAULT 'linked',
    UNIQUE(book_id, character_id)
);

CREATE TABLE IF NOT EXISTS bible_entries (
    id TEXT PRIMARY KEY, book_id TEXT NOT NULL REFERENCES books(id) ON DELETE CASCADE,
    category TEXT NOT NULL, title TEXT NOT NULL, summary TEXT DEFAULT '', content_md TEXT DEFAULT '',
    created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS chapters (
    id TEXT PRIMARY KEY, book_id TEXT NOT NULL REFERENCES books(id) ON DELETE CASCADE,
    chapter_number INTEGER NOT NULL, title TEXT NOT NULL, outline_summary TEXT DEFAULT '',
    UNIQUE(book_id, chapter_number)
);

CREATE TABLE IF NOT EXISTS scenes (
    id TEXT PRIMARY KEY, chapter_id TEXT NOT NULL REFERENCES chapters(id) ON DELETE CASCADE,
    scene_order INTEGER NOT NULL, title TEXT DEFAULT ''
);

CREATE TABLE IF NOT EXISTS scene_versions (
    id TEXT PRIMARY KEY, scene_id TEXT NOT NULL REFERENCES scenes(id) ON DELETE CASCADE,
    tier TEXT NOT NULL, content_md TEXT NOT NULL DEFAULT '', word_count INTEGER NOT NULL DEFAULT 0,
    updated_at INTEGER NOT NULL, UNIQUE(scene_id, tier)
);

CREATE VIRTUAL TABLE IF NOT EXISTS fts_manuscript USING fts5(scene_version_id UNINDEXED, scene_id UNINDEXED, tier UNINDEXED, content_md);

COMMIT;
