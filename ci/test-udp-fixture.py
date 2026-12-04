import ast
import concurrent.futures
import pathlib
import socket
import socketserver
import subprocess
import sys
import threading
import re

# Load the actual handler and lock without launching Xray.
source = pathlib.Path(__file__).with_name("android-reality-fixture.py")
tree = ast.parse(source.read_text())
nodes = [n for n in tree.body if
         isinstance(n, ast.ClassDef) and n.name == "UDPDNS" or
         isinstance(n, ast.Assign) and any(isinstance(t, ast.Name) and t.id == "udp_log_lock" for t in n.targets)]
if "--worker" in sys.argv:
    exec(compile(ast.Module(body=nodes, type_ignores=[]), str(source), "exec"))
    with socketserver.ThreadingUDPServer(("127.0.0.1", 0), UDPDNS) as server:
        thread = threading.Thread(target=server.serve_forever)
        thread.start()
        def query(i):
            q = i.to_bytes(2, "big") + bytes.fromhex("01000001000000000000") + b"\x04test\x05local\x00\x00\x01\x00\x01"
            with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as sock:
                sock.settimeout(5)
                sock.sendto(q, server.server_address)
                a, addr = sock.recvfrom(512)
                assert addr == server.server_address
                assert a == q[:2] + bytes.fromhex("81800001000100000000") + q[12:] + bytes.fromhex("c00c000100010000003c00047f000001")
        try:
            with concurrent.futures.ThreadPoolExecutor(max_workers=4) as pool:
                list(pool.map(query, range(10000, 10200)))
        finally:
            server.shutdown()
            thread.join()
else:
    result = subprocess.run([sys.executable, "-u", __file__, "--worker"], capture_output=True, text=True, check=True, timeout=60)
    ids = list(map(int, re.findall(r"^UDP_DNS (\d+) ", result.stdout, re.M)))
    assert len(ids) == 200 and set(ids) == set(range(10000, 10200)), result.stdout
    assert not result.stderr, result.stderr
    print("UDP fixture concurrency: 200 unique IDs verified")
