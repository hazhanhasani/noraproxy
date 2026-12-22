-- Separate additive migration; safe to apply once after schema.sql.
CREATE TABLE IF NOT EXISTS theme_assets (
 digest TEXT PRIMARY KEY CHECK (length(digest)=64 AND digest NOT GLOB '*[^0-9a-f]*'),
 data BLOB NOT NULL,
 bytes INTEGER NOT NULL CHECK (bytes BETWEEN 57 AND 262144 AND bytes=length(data)),
 width INTEGER NOT NULL CHECK (width BETWEEN 1 AND 1024),
 height INTEGER NOT NULL CHECK (height BETWEEN 1 AND 1024),
 created_ms INTEGER NOT NULL,
 publish_ms INTEGER
) STRICT;
