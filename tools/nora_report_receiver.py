"""Private, aggregate-only receiver. Deploy behind a restrictive HTTPS reverse proxy."""
import argparse
from datetime import datetime, timedelta, timezone
from http import HTTPStatus
from io import BytesIO
import json
import re
import sqlite3
from pathlib import Path
from wsgiref.simple_server import WSGIRequestHandler, make_server

PATH = "/v1/bug-reports"
MAX_BYTES = 2048
CODES = frozenset({
    "native_start_failed", "preparation_failed", "confirmation_timeout",
    "invalid_configuration", "process_crash", "process_native_crash", "process_anr",
    "active_route_probe_failed", "underlying_network_lost", "auto_recovery_failed",
})
FIELDS = {"schema", "batch", "app_version", "android_api", "events"}


def unique_object(items):
    values = {}
    for key, value in items:
        if key in values:
            raise ValueError("duplicate key")
        values[key] = value
    return values


def validate(raw):
    obj = json.loads(raw.decode("utf-8"), object_pairs_hook=unique_object)
    if not isinstance(obj, dict) or set(obj) != FIELDS:
        raise ValueError("unexpected fields")
    if type(obj["schema"]) is not int or obj["schema"] != 1:
        raise ValueError("unsupported schema")
    if not isinstance(obj["batch"], str) or not re.fullmatch(r"[a-f0-9]{32}", obj["batch"]):
        raise ValueError("invalid batch")
    if not isinstance(obj["app_version"], str) or not re.fullmatch(r"\d{1,3}\.\d{1,3}\.\d{1,3}(?:-dev)?", obj["app_version"], re.ASCII):
        raise ValueError("invalid version")
    if type(obj["android_api"]) is not int or not 24 <= obj["android_api"] <= 100:
        raise ValueError("invalid android API")
    events = obj["events"]
    if not isinstance(events, dict) or not events or not set(events) <= CODES:
        raise ValueError("invalid event code")
    if any(type(n) is not int or not 1 <= n <= 8 for n in events.values()):
        raise ValueError("invalid event count")
    return obj


class Receiver:
    def __init__(self, path, clock=lambda: datetime.now(timezone.utc), batch_budget=300):
        self.path, self.clock, self.batch_budget = str(path), clock, batch_budget
        with sqlite3.connect(self.path) as db:
            db.executescript("""
                CREATE TABLE IF NOT EXISTS batches (
                    nonce TEXT PRIMARY KEY, expires TEXT NOT NULL
                );
                CREATE TABLE IF NOT EXISTS daily (
                    day TEXT NOT NULL, app TEXT NOT NULL, api INTEGER NOT NULL,
                    code TEXT NOT NULL, count INTEGER NOT NULL,
                    PRIMARY KEY(day, app, api, code)
                );
                CREATE TABLE IF NOT EXISTS quota (
                    minute INTEGER PRIMARY KEY, used INTEGER NOT NULL
                );
            """)

    def prune(self, db, now):
        today = now.date()
        db.execute("DELETE FROM daily WHERE day < ?", ((today - timedelta(days=29)).isoformat(),))
        db.execute("DELETE FROM batches WHERE expires <= ?", (now.isoformat(),))
        db.execute("DELETE FROM quota WHERE minute < ?", (int(now.timestamp()) // 60 - 1,))

    def store(self, report):
        now = self.clock()
        day, minute = now.date().isoformat(), int(now.timestamp()) // 60
        with sqlite3.connect(self.path, timeout=3) as db:
            db.execute("BEGIN IMMEDIATE")
            self.prune(db, now)
            if db.execute("SELECT 1 FROM batches WHERE nonce = ?", (report["batch"],)).fetchone():
                return 202
            used = db.execute("SELECT used FROM quota WHERE minute = ?", (minute,)).fetchone()
            if used and used[0] >= self.batch_budget:
                return 429
            db.execute("INSERT INTO quota VALUES (?,1) ON CONFLICT(minute) DO UPDATE SET used=used+1", (minute,))
            db.execute("INSERT INTO batches VALUES (?,?)",
                       (report["batch"], (now + timedelta(days=3)).isoformat()))
            for code, count in report["events"].items():
                db.execute("""
                    INSERT INTO daily VALUES (?,?,?,?,?)
                    ON CONFLICT(day,app,api,code) DO UPDATE SET count=count+excluded.count
                """, (day, report["app_version"], report["android_api"], code, count))
        return 202

    def summary(self):
        with sqlite3.connect(self.path) as db:
            self.prune(db, self.clock())
            return db.execute("SELECT day,app,api,code,count FROM daily ORDER BY day DESC,app,api,code").fetchall()

    def __call__(self, env, start_response):
        status = self.handle(env)
        headers = [("Content-Length", "0"), ("Cache-Control", "no-store")]
        if status == 429:
            headers.append(("Retry-After", "60"))
        start_response(f"{status} {HTTPStatus(status).phrase}", headers)
        return [b""]

    def handle(self, env):
        if env.get("PATH_INFO") != PATH or env.get("QUERY_STRING"):
            return 404
        if env.get("REQUEST_METHOD") != "POST":
            return 405
        if env.get("CONTENT_TYPE", "").split(";", 1)[0].strip().lower() != "application/json":
            return 415
        length = env.get("CONTENT_LENGTH", "")
        if not re.fullmatch(r"[0-9]{1,8}", length):
            return 411
        length = int(length)
        if length == 0:
            return 400
        if length > MAX_BYTES:
            return 413
        try:
            raw = env.get("wsgi.input", BytesIO()).read(length)
            if len(raw) != length:
                return 400
            return self.store(validate(raw))
        except (ValueError, RecursionError, UnicodeError):
            return 400
        except sqlite3.Error:
            return 503


class QuietHandler(WSGIRequestHandler):
    def log_message(self, *_):
        pass


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--db", type=Path, required=True)
    parser.add_argument("--port", type=int, default=8769)
    parser.add_argument("command", choices=["serve-dev", "summary"])
    args = parser.parse_args()
    receiver = Receiver(args.db)
    if args.command == "summary":
        for row in receiver.summary():
            print(json.dumps(row, ensure_ascii=False))
    else:
        with make_server("127.0.0.1", args.port, receiver, handler_class=QuietHandler) as server:
            server.serve_forever()


if __name__ == "__main__":
    main()
