-- منابع جایگزین دیتا برای هر بازی و لینک جایگزین بایوس
ALTER TABLE games ADD COLUMN alt_data_url TEXT;
ALTER TABLE games ADD COLUMN alt_manifest_url TEXT;

INSERT OR IGNORE INTO settings(key, value, updated_at) VALUES
  ('bios_url', '', '2026-01-01T00:00:00.000Z');
