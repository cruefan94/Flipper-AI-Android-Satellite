import sys, pathlib, unittest, threading, urllib.request, urllib.error, json
from unittest.mock import Mock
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
