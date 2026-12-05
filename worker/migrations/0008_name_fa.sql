-- Persian game name shown under the English name in the app, site and admin panel.
ALTER TABLE games ADD COLUMN name_fa TEXT NOT NULL DEFAULT '';
