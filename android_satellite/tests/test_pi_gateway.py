import sys, pathlib, unittest, threading, urllib.request, urllib.error, json
from unittest.mock import Mock
import os, socket, ssl, subprocess, tempfile, time
sys.path.insert(0,str(pathlib.Path(__file__).resolve().parents[1]/'pi_gateway'))
import pi_gateway as g
class Tests(unittest.TestCase):
    def test_telemetry(self):
        v=g.telemetry();self.assertEqual(v['protocol'],'ncs-pi-status-v1');self.assertGreaterEqual(v['uptime_seconds'],0);self.assertGreaterEqual(v['memory_available_kib'],0)
    def test_p4_parser(self):
        html="<h1>Northern Circuit P4</h1>"+"".join(f"<dt>{a}</dt><dd>{b}</dd>" for a,b in [("Wi-Fi","Connected"),("Uptime","12 min 09 s"),("Free heap","100 KiB"),("Free PSRAM","200 KiB"),("Chip revision","ESP32-P4 v3.1"),("Flash","16 MiB")])
        self.assertEqual(g.parse_p4(html)["flash"],"16 MiB")
        for bad in (html.replace("Connected","Unknown"),html.replace("Northern Circuit P4","Other"),html+"<dt>Flash</dt><dd>16 MiB</dd>"):
            with self.assertRaises(ValueError):g.parse_p4(bad)
    def test_tls_listener_defers_handshake(self):
        server=Mock()
        original_socket=object()
        server.socket=original_socket
        context=Mock()
        wrapped=object()
        context.wrap_socket.return_value=wrapped
        g.wrap_tls_listener(server,context)
        context.wrap_socket.assert_called_once_with(original_socket,server_side=True,do_handshake_on_connect=False)
        self.assertIs(server.socket,wrapped)
    def test_idle_tls_peer_does_not_block_second_status_request(self):
        with tempfile.TemporaryDirectory() as directory:
            cert=pathlib.Path(directory)/"cert.pem"
            key=pathlib.Path(directory)/"key.pem"
            subprocess.run(["openssl","req","-x509","-newkey","rsa:2048","-keyout",str(key),"-out",str(cert),"-days","1","-nodes","-subj","/CN=localhost"],check=True,capture_output=True)
            server_context=ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
            server_context.load_cert_chain(str(cert),str(key))
            with g.ThreadingHTTPServer(("127.0.0.1",0),g.Handler) as server:
                g.wrap_tls_listener(server,server_context)
                worker=threading.Thread(target=server.serve_forever,daemon=True)
                worker.start()
                idle=None
                try:
                    idle=socket.create_connection(("127.0.0.1",server.server_port),timeout=2)
                    client_context=ssl.create_default_context()
                    client_context.check_hostname=False
                    client_context.verify_mode=ssl.CERT_NONE
                    started=time.monotonic()
                    with socket.create_connection(("127.0.0.1",server.server_port),timeout=2) as raw:
                        with client_context.wrap_socket(raw,server_hostname="localhost") as client:
                            client.settimeout(3)
                            client.sendall(b"GET /status HTTP/1.1\\r\\nHost: localhost\\r\\nConnection: close\\r\\n\\r\\n")
                            response=b""
                            while True:
                                chunk=client.recv(4096)
                                if not chunk: break
                                response+=chunk
                    self.assertIn(b"200 OK",response)
                    self.assertIn(b"ncs-pi-status-v1",response)
                    self.assertLess(time.monotonic()-started,3)
                finally:
                    if idle is not None: idle.close()
                    server.shutdown()
                    worker.join(timeout=2)
    def test_routes(self):
        with g.ThreadingHTTPServer(('127.0.0.1',0),g.Handler) as s:
            t=threading.Thread(target=s.serve_forever,daemon=True);t.start()
            try:
                base='http://127.0.0.1:'+str(s.server_port)
                with urllib.request.urlopen(base+'/status') as r:
                    self.assertEqual(r.headers['Cache-Control'],'no-store');self.assertEqual(json.load(r)['protocol'],'ncs-pi-status-v1')
                for path,method,code in [('/audio','GET',404),('/status?x=1','GET',404),('/status','POST',501)]:
                    with self.assertRaises(urllib.error.HTTPError) as e:urllib.request.urlopen(urllib.request.Request(base+path,method=method))
                    self.assertEqual(e.exception.code,code)
            finally:s.shutdown();t.join()
if __name__=='__main__':unittest.main()
