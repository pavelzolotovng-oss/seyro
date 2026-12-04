"""Host-side wire integration; no production endpoints or credentials."""
import contextlib
import json
import pathlib
import socket
import socketserver
import ssl
import struct
import subprocess
import sys
import tempfile
import threading
import time
import uuid

binary = str(pathlib.Path(sys.argv[1]).resolve())
manifest = pathlib.Path(sys.argv[2])

def port():
    with socket.socket() as s:
        s.bind(("127.0.0.1", 0))
        return s.getsockname()[1]

def exact(s, n):
    result = b""
    while len(result) < n:
        chunk = s.recv(n-len(result))
        if not chunk:
            raise EOFError("unexpected EOF")
        result += chunk
    return result

class Echo(socketserver.BaseRequestHandler):
    def handle(self):
        assert exact(self.request,4) == b"PING"
        self.request.sendall(self.client_address[0].encode()+b"\n")

class DNS(socketserver.BaseRequestHandler):
    def handle(self):
        n = struct.unpack("!H", exact(self.request,2))[0]
        q = exact(self.request,n)
        assert q[12:] == b"\x04test\x05local\x00\x00\x01\x00\x01"
        a = q[:2]+b"\x81\x80\x00\x01\x00\x01\x00\x00\x00\x00"+q[12:]+b"\xc0\x0c\x00\x01\x00\x01\x00\x00\x00\x3c\x00\x04\x7f\x00\x00\x01"
        self.request.sendall(struct.pack("!H",len(a))+a)

udp_log_lock = threading.Lock()

class UDPDNS(socketserver.BaseRequestHandler):
    def handle(self):
        q, sock = self.request
        if len(q) < 12 or q[2:12] != b"\x01\x00\x00\x01\x00\x00\x00\x00\x00\x00" or q[12:] != b"\x04test\x05local\x00\x00\x01\x00\x01":
            raise ValueError("Invalid UDP DNS question")
        a = q[:2]+b"\x81\x80\x00\x01\x00\x01\x00\x00\x00\x00"+q[12:]+b"\xc0\x0c\x00\x01\x00\x01\x00\x00\x00\x3c\x00\x04\x7f\x00\x00\x01"
        sock.sendto(a, self.client_address)
        with udp_log_lock:
            import os
            os.write(sys.stdout.fileno(), f"UDP_DNS {int.from_bytes(q[:2], 'big')} {self.client_address}\n".encode())

def socks(p, target):
    s = socket.create_connection(("127.0.0.1",p), timeout=5)
    try:
        s.sendall(b"\x05\x01\x00")
        assert exact(s,2)==b"\x05\x00"
        s.sendall(b"\x05\x01\x00\x01\x7f\x00\x00\x01"+struct.pack("!H",target))
        h=exact(s,4)
        if h[1]: raise OSError("SOCKS failure "+str(h[1]))
        if h[3] == 1: exact(s,6)
        elif h[3] == 4: exact(s,18)
        elif h[3] == 3: exact(s,exact(s,1)[0]+2)
        else: raise AssertionError("Invalid SOCKS address type")
        return s
    except BaseException:
        s.close()
        raise

def stop(p):
    if p.poll() is None:
        p.terminate()
        try: p.wait(timeout=5)
        except subprocess.TimeoutExpired:
            p.kill()
            p.wait()

def wait_port(p, process):
    for _ in range(100):
        if process.poll() is not None: raise RuntimeError("fixture exited")
        # Check Linux LISTEN state without injecting an invalid TLS ClientHello.
        with open("/proc/net/tcp") as table:
            for line in table.readlines()[1:]:
                fields = line.split()
                if fields[1] == f"0100007F:{p:04X}" and fields[3] == "0A":
                    return
        time.sleep(.1)
    raise RuntimeError("fixture did not listen")

with tempfile.TemporaryDirectory() as tmp, contextlib.ExitStack() as stack:
    root=pathlib.Path(tmp)
    for cls in (Echo,DNS):
        srv=stack.enter_context(socketserver.ThreadingTCPServer(("127.0.0.1",0),cls))
        threading.Thread(target=srv.serve_forever,daemon=True).start()
        stack.callback(srv.shutdown)
        if cls is Echo: echo=srv.server_address[1]
        else: dns=srv.server_address[1]
    udp_dns = stack.enter_context(socketserver.ThreadingUDPServer(("127.0.0.1",0), UDPDNS))
    threading.Thread(target=udp_dns.serve_forever,daemon=True).start()
    stack.callback(udp_dns.shutdown)
    direct=stack.enter_context(socketserver.ThreadingTCPServer(("127.0.0.1",0),Echo))
    threading.Thread(target=direct.serve_forever,daemon=True).start()
    stack.callback(direct.shutdown)
    direct_port=direct.server_address[1]
    subprocess.run(["openssl","req","-x509","-newkey","rsa:2048","-nodes","-days","1","-subj","/CN=fixture.test","-keyout",str(root/"key"),"-out",str(root/"cert")],check=True,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
    tls=port()
    # A concurrent TLS target avoids a serial openssl s_server blocking
    # a real handshake behind the Reality listener readiness probe.
    ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    ctx.minimum_version = ssl.TLSVersion.TLSv1_3
    ctx.load_cert_chain(str(root/"cert"),str(root/"key"))
    ctx.set_alpn_protocols(["h2","http/1.1"])
    class TLS(socketserver.BaseRequestHandler):
        def handle(self):
            self.request.settimeout(5)
            try:
                with ctx.wrap_socket(self.request,server_side=True) as conn:
                    print("TLS fixture negotiated", conn.version(), conn.selected_alpn_protocol(), flush=True)
                    conn.recv(4096)
            except OSError as exc:
                print("TLS fixture connection ended:", repr(exc), flush=True)
    class ThreadedTLS(socketserver.ThreadingTCPServer):
        daemon_threads = True
    target = stack.enter_context(ThreadedTLS(("127.0.0.1",tls),TLS))
    threading.Thread(target=target.serve_forever,daemon=True).start()
    stack.callback(target.shutdown)
    # Generate raw X25519 keys using OpenSSL; DER ends with the 32-byte key.
    import base64
    priv=subprocess.check_output(["openssl","genpkey","-algorithm","X25519","-outform","DER"])
    pub=subprocess.check_output(["openssl","pkey","-inform","DER","-pubout","-outform","DER"],input=priv)
    enc=lambda b:base64.urlsafe_b64encode(b[-32:]).decode().rstrip("=")
    user=str(uuid.uuid4())
    ports={t:port() for t in ("tcp","xhttp")}
    local=port()
    def stream(t,server):
        reality={"show":True,"target":f"127.0.0.1:{tls}","serverNames":["fixture.test"],"privateKey":enc(priv),"shortIds":["abcd"]} if server else {"show":True,"serverName":"fixture.test","fingerprint":"chrome","publicKey":enc(pub),"shortId":"abcd","spiderX":"/"}
        result={"network":t,"security":"reality","realitySettings":reality}
        if t=="xhttp": result["xhttpSettings"]={"path":"/fixture/","mode":"auto"}
        return result
    def launch(name,cfg,p):
        file=root/(name+".json")
        cfg["log"] = {"loglevel":"debug","access":str(manifest.parent/(name+".access"))}
        file.write_text(json.dumps(cfg))
        proc=subprocess.Popen([binary,"run","-c",str(file)])
        stack.callback(stop,proc)
        wait_port(p,proc)
        return proc
    def fixture_freedom(*allowed_ports):
        # Permit only the exact loopback endpoints owned by this CI fixture.
        return {"finalRules":[{"action":"allow","network":"tcp","ip":["127.0.0.1/32"],"port":",".join(map(str,allowed_ports))}]}
    def server(t):
        account={"id":user}
        if t=="tcp": account["flow"]="xtls-rprx-vision"
        return launch("server-"+t,{"inbounds":[{"listen":"127.0.0.1","port":ports[t],"protocol":"vless","settings":{"clients":[account],"decryption":"none"},"streamSettings":stream(t,True)}],"outbounds":[{"protocol":"freedom","settings":{"finalRules":[{"action":"allow","network":"tcp","ip":["127.0.0.1/32"],"port":str(echo)}]}}]},ports[t])
    # Android reaches the host through the emulator's special host address.
    def android_config(t):
        account={"id":user,"encryption":"none"}
        if t=="tcp": account["flow"]="xtls-rprx-vision"
        return {"log":{"loglevel":"warning"},"inbounds":[{"tag":"tun","protocol":"tun","settings":{"name":"seyro","MTU":1500}}],"outbounds":[{"tag":"proxy","protocol":"vless","settings":{"vnext":[{"address":"10.0.2.2","port":ports[t],"users":[account]}]},"streamSettings":stream(t,False)},{"tag":"direct","protocol":"freedom"}],"routing":{"rules":[]}}
    processes={t:server(t) for t in ports}
    # A host-only control channel is driven by the CI runner, not the VPN app.
    manifest.with_suffix(".tmp").write_text(json.dumps({"tcp":android_config("tcp"),"xhttp":android_config("xhttp"),"udp_dns_port":udp_dns.server_address[1]}))
    manifest.with_suffix(".tmp").replace(manifest)
    import signal
    signal.signal(signal.SIGTERM,lambda *_:sys.exit(0))
    while True:
        command=manifest.with_suffix(".command")
        if command.exists():
            action=command.read_text().strip()
            command.unlink()
            verb,t=action.split()
            if verb=="stop": stop(processes[t])
            elif verb=="start": processes[t]=server(t)
            else: raise ValueError(action)
            manifest.with_suffix(".ack").write_text(action)
        time.sleep(.1)
