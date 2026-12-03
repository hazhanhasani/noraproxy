CREATE TABLE IF NOT EXISTS activity_receipts (
  day INTEGER NOT NULL,
  receipt TEXT NOT NULL,
  PRIMARY KEY (day, receipt)
);
CREATE TABLE IF NOT EXISTS activity_quota (minute INTEGER PRIMARY KEY, used INTEGER NOT NULL);
CREATE VIEW IF NOT EXISTS activity_ingest AS SELECT NULL AS day, NULL AS receipt, NULL AS minute;
CREATE TRIGGER IF NOT EXISTS activity_ingest_once INSTEAD OF INSERT ON activity_ingest
WHEN NOT EXISTS (SELECT 1 FROM activity_receipts WHERE day = NEW.day AND receipt = NEW.receipt)
 AND COALESCE((SELECT used FROM activity_quota WHERE minute = NEW.minute), 0) < 240
 AND (SELECT COUNT(*) FROM activity_receipts WHERE day = NEW.day) < 25000
BEGIN
  INSERT INTO activity_receipts(day, receipt) VALUES(NEW.day, NEW.receipt);
  INSERT INTO activity_quota(minute, used) VALUES(NEW.minute, 1)
    ON CONFLICT(minute) DO UPDATE SET used = used + 1;
END;
