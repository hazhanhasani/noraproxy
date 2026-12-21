CREATE TABLE IF NOT EXISTS theme_state (
 id INTEGER PRIMARY KEY CHECK (id = 1),
 version INTEGER NOT NULL DEFAULT 0 CHECK (version >= 0),
 revision INTEGER NOT NULL DEFAULT 0 CHECK (revision >= 0),
 draft TEXT NOT NULL DEFAULT '[]',
 active_rules TEXT NOT NULL DEFAULT '[]',
 envelope TEXT,
 expires_ms INTEGER,
 pending_rules TEXT,
 pending_ms INTEGER,
 reason TEXT
);
CREATE TABLE IF NOT EXISTS theme_history (
 revision INTEGER PRIMARY KEY CHECK (revision > 0),
 rules TEXT NOT NULL,
 reason TEXT NOT NULL
);
CREATE TRIGGER IF NOT EXISTS theme_snapshot AFTER UPDATE OF revision ON theme_state
 WHEN NEW.revision > OLD.revision
 BEGIN
  INSERT INTO theme_history(revision,rules,reason) VALUES (NEW.revision,NEW.active_rules,NEW.reason);
 END;
INSERT OR IGNORE INTO theme_state (id) VALUES (1);
