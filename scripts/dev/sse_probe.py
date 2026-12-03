#!/usr/bin/env python3
"""Bounded synthetic SSE probe. No SMS, database, or credentials."""
import argparse
import http.client
import threading
import time
from http.server import BaseHTTPRequestHandler, HTTPServer
from urllib.parse import urlsplit

PATH = '/sse-probe'
COUNT = 4
INTERVAL = 2.0


class Handler(BaseHTTPRequestHandler):
    protocol_version = 'HTTP/1.1'

    def setup(self):
        super().setup()
        self.connection.settimeout(8)

    def log_message(self, *_):
        pass

    def do_GET(self):
        self.close_connection = True
        if self.path != PATH:
            self.send_error(404)
            return
        self.send_response(200)
        self.send_header('Content-Type', 'text/event-stream')
        self.send_header('Cache-Control', 'no-cache, no-transform')
        self.send_header('X-Accel-Buffering', 'no')
        self.send_header('Connection', 'close')
        self.end_headers()
        for i in range(COUNT):
            if i:
                time.sleep(INTERVAL)
            self.wfile.write(f'data: probe-{i}\n\n'.encode('ascii'))
            self.wfile.flush()


def check(url):
    parsed = urlsplit(url)
    if parsed.path != PATH or parsed.query or parsed.fragment or parsed.username or parsed.password:
        raise ValueError('Use the exact probe path without credentials or query parameters')
    if parsed.scheme == 'https' and parsed.hostname:
        conn = http.client.HTTPSConnection(parsed.hostname, parsed.port or 443, timeout=8)
    elif parsed.scheme == 'http' and parsed.hostname == '127.0.0.1' and parsed.port:
        conn = http.client.HTTPConnection(parsed.hostname, parsed.port, timeout=8)
    else:
        raise ValueError('HTTPS required except for the local loopback test')
    try:
        start = time.monotonic()
        conn.request('GET', PATH, headers={'Accept': 'text/event-stream', 'Accept-Encoding': 'identity'})
        response = conn.getresponse()
        if response.status != 200 or response.getheader('Content-Type', '').split(';')[0].strip() != 'text/event-stream':
            raise ValueError('Unexpected HTTP status or content type')
        arrivals = []
        for i in range(COUNT):
            if response.readline(256) != f'data: probe-{i}\n'.encode('ascii') or response.readline(256) != b'\n':
                raise ValueError('Unexpected event format or missing event')
            arrivals.append(time.monotonic() - start)
        gaps = [b - a for a, b in zip(arrivals, arrivals[1:])]
        print('EVENTS=' + str(len(arrivals)))
        print('FIRST_SECONDS=%.3f' % arrivals[0])
        print('GAPS_SECONDS=' + ','.join('%.3f' % x for x in gaps))
        if arrivals[0] > 4 or any(not 1 <= gap <= 4 for gap in gaps):
            raise ValueError('Timing outside bounds; buffering or slow transport possible')
        print('SSE_PROBE=PASS')
    finally:
        conn.close()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest='mode', required=True)
    sub.add_parser('selftest')
    serve = sub.add_parser('serve')
    serve.add_argument('--port', type=int, required=True)
    client = sub.add_parser('check')
    client.add_argument('url')
    args = parser.parse_args()
    if args.mode == 'check':
        check(args.url)
        return
    port = args.port if args.mode == 'serve' else 0
    if args.mode == 'serve' and not 1024 <= port <= 65535:
        parser.error('Use only a dedicated reserved nonprivileged port')
    with HTTPServer(('127.0.0.1', port), Handler) as server:
        server.timeout = 90 if args.mode == 'serve' else 8
        if args.mode == 'serve':
            print('PROBE_LISTENER=LOOPBACK_ONLY; ONE_REQUEST; WAIT_LIMIT=90s', flush=True)
            server.handle_request()
        else:
            worker = threading.Thread(target=server.handle_request, daemon=True)
            worker.start()
            try:
                check(f'http://127.0.0.1:{server.server_port}{PATH}')
            finally:
                worker.join(timeout=10)
            print('PROXY=NOT_TESTED')


if __name__ == '__main__':
    try:
        main()
    except (OSError, ValueError, http.client.HTTPException) as exc:
        print('SSE_PROBE=FAIL (%s)' % type(exc).__name__)
        raise SystemExit(1)
