#!/usr/bin/env python3
"""Read-only Pi status gateway. Requires TLS cert/key supplied by owner."""
import argparse
import ipaddress
import json
import ssl
import http.client
import re
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

P4_ADDRESS = None

def private_address(value):
    addr = ipaddress.IPv4Address(value)
    if not any(addr in ipaddress.IPv4Network(n) for n in ('10.0.0.0/8', '172.16.0.0/12', '192.168.0.0/16')):
        raise ValueError('Expected an RFC1918 IPv4 address')
    return str(addr)

def parse_p4(body):
    if '<h1>Northern Circuit P4</h1>' not in body:
        raise ValueError('Not the expected P4 status page')
    specs = {
        'wifi': ('Wi-Fi', r'Connected|Disconnected'),
        'uptime': ('Uptime', r'[0-9]+ min [0-9]{2} s'),
        'heap': ('Free heap', r'[0-9]+ KiB'),
        'psram': ('Free PSRAM', r'[0-9]+ KiB'),
        'chip': ('Chip revision', r'ESP32-P4 v[0-9]+\.[0-9]+'),
        'flash': ('Flash', r'[0-9]+ MiB'),
    }
    out = {}
    for key, (label, pattern) in specs.items():
        matches = re.findall(r'<dt>' + re.escape(label) + r'</dt><dd>([^<]{1,64})</dd>', body)
        if len(matches) != 1 or not re.fullmatch(pattern, matches[0]):
            raise ValueError('Unexpected telemetry field')
        out[key] = matches[0]
    return out

def read_p4(address):
    connection = http.client.HTTPConnection(private_address(address), 80, timeout=3)
    try:
        connection.request('GET', '/', headers={'Accept': 'text/html'})
        r = connection.getresponse()
        if r.status != 200 or not r.getheader('Content-Type', '').lower().startswith('text/html'):
            raise ValueError('Unexpected P4 response')
        data = r.read(8193)
        if len(data) > 8192:
            raise ValueError('P4 response too large')
        return parse_p4(data.decode('utf-8'))
    finally:
        connection.close()

def telemetry():
    uptime = int(float(Path('/proc/uptime').read_text().split()[0]))
    memory = next(int(line.split()[1]) for line in Path('/proc/meminfo').read_text().splitlines() if line.startswith('MemAvailable:'))
    out = {'protocol': 'ncs-pi-status-v1', 'uptime_seconds': uptime, 'memory_available_kib': memory}
    try:
        temp = int(Path('/sys/class/thermal/thermal_zone0/temp').read_text()) / 1000
        if -40 <= temp <= 150:
            out['cpu_temp_c'] = temp
    except (OSError, ValueError):
        pass
    if P4_ADDRESS:
        try:
            out['p4'] = {'state': 'reachable', **read_p4(P4_ADDRESS)}
        except (OSError, ValueError, http.client.HTTPException):
            out['p4'] = {'state': 'unavailable'}
    else:
        out['p4'] = {'state': 'not_configured'}
    return out

class Handler(BaseHTTPRequestHandler):
    def setup(self):
        self.request.settimeout(5)
        super().setup()

    def do_GET(self):
        if self.path != '/status':
            self.send_error(404)
            return
        try:
            body = json.dumps(telemetry(), allow_nan=False).encode()
        except (OSError, ValueError, StopIteration):
            self.send_error(503)
            return
        self.send_response(200)
        self.send_header('Content-Type', 'application/json')
        self.send_header('Cache-Control', 'no-store')
        self.send_header('Content-Length', str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def log_message(self, fmt, *args):
        pass

def wrap_tls_listener(server, context):
    """Defer TLS negotiation until the request thread has installed its timeout."""
    server.socket = context.wrap_socket(
        server.socket, server_side=True, do_handshake_on_connect=False
    )

def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('--bind', required=True, help='Private Pi LAN IPv4 address')
    p.add_argument('--port', type=int, default=8443)
    p.add_argument('--p4', help='Optional P4 private IPv4 address')
    p.add_argument('--cert', required=True)
    p.add_argument('--key', required=True)
    args = p.parse_args()
    global P4_ADDRESS
    try:
        private_address(args.bind)
        P4_ADDRESS = private_address(args.p4) if args.p4 else None
    except ValueError as e:
        p.error(str(e))
    ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    ctx.minimum_version = ssl.TLSVersion.TLSv1_2
    ctx.load_cert_chain(args.cert, args.key)
    with ThreadingHTTPServer((args.bind, args.port), Handler) as server:
        wrap_tls_listener(server, ctx)
        server.serve_forever()

if __name__ == '__main__':
    main()
