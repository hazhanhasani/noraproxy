"""Disposable CI byte relay for the fixed immutable TLS fixture, not a production proxy."""
import asyncio
import json
from pathlib import Path
import sys

HOST, PORT = "raw.githubusercontent.com", 443


async def run(port_file, report_file):
    sessions = []
    def report():
        tmp = report_file.with_suffix(".tmp")
        tmp.write_text(json.dumps(sessions) + "\n")
        tmp.replace(report_file)

    async def accept(client, client_writer):
        session = {"connected": False, "up": 0, "down": 0, "closed": False}
        sessions.append(session)
        report()
        server_writer = None
        try:
            if len(sessions) > 2:
                return
            server, server_writer = await asyncio.wait_for(asyncio.open_connection(HOST, PORT), 5)
            session["connected"] = True
            report()

            async def pipe(reader, writer, key):
                while data := await reader.read(16384):
                    writer.write(data)
                    await writer.drain()
                    session[key] += len(data)
                    report()
                if writer.can_write_eof():
                    writer.write_eof()

            await asyncio.wait_for(asyncio.gather(
                pipe(client, server_writer, "up"),
                pipe(server, client_writer, "down")), 20)
        except (OSError, TimeoutError) as error:
            session["error"] = type(error).__name__
        finally:
            client_writer.close()
            if server_writer is not None:
                server_writer.close()
            session["closed"] = True
            report()

    async with await asyncio.start_server(accept, "127.0.0.1", 0) as listener:
        port_file.write_text(str(listener.sockets[0].getsockname()[1]) + "\n")
        report()
        await listener.serve_forever()


if __name__ == "__main__":
    if len(sys.argv) != 3:
        raise SystemExit("usage: fixture_relay.py PORT_FILE REPORT_FILE")
    asyncio.run(run(Path(sys.argv[1]), Path(sys.argv[2])))
