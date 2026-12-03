CREATE TABLE IF NOT EXISTS report_batches (nonce TEXT PRIMARY KEY, expires TEXT NOT NULL);
CREATE INDEX IF NOT EXISTS report_batches_expiry ON report_batches(expires);
CREATE TABLE IF NOT EXISTS report_quota (minute INTEGER PRIMARY KEY, used INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS report_daily (
 day TEXT NOT NULL, app TEXT NOT NULL, api INTEGER NOT NULL, code TEXT NOT NULL, count INTEGER NOT NULL,
 PRIMARY KEY (day, app, api, code)
);
CREATE VIEW IF NOT EXISTS report_ingest AS SELECT NULL AS nonce, NULL AS expires, NULL AS minute,
  NULL AS day, NULL AS app, NULL AS api, NULL AS events WHERE 0;
CREATE TRIGGER IF NOT EXISTS report_ingest_once INSTEAD OF INSERT ON report_ingest BEGIN
  INSERT OR IGNORE INTO report_batches(nonce, expires)
    SELECT NEW.nonce, NEW.expires
    WHERE coalesce((SELECT used FROM report_quota WHERE minute=NEW.minute), 0) < 120;
  INSERT INTO report_quota(minute, used) SELECT NEW.minute, 1 WHERE changes()=1
    ON CONFLICT(minute) DO UPDATE SET used=used+1;
  INSERT INTO report_daily(day, app, api, code, count)
    SELECT NEW.day, NEW.app, NEW.api, key, value FROM json_each(NEW.events) WHERE changes()=1
    ON CONFLICT(day, app, api, code) DO UPDATE SET count=count+excluded.count;
END;
