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
        cfg["log"] = {"loglevel":"debug"}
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
        return launch("server-"+t,{"inbounds":[{"listen":"127.0.0.1","port":ports[t],"protocol":"vless","settings":{"clients":[account],"decryption":"none"},"streamSettings":stream(t,True)}],"outbounds":[{"protocol":"freedom","sendThrough":"127.0.0.2","settings":fixture_freedom(echo,dns)}]},ports[t])
    def client(t):
        account={"id":user,"encryption":"none"}
        if t=="tcp": account["flow"]="xtls-rprx-vision"
        return launch("client",{"inbounds":[{"listen":"127.0.0.1","port":local,"protocol":"socks","settings":{"auth":"noauth"}}],"outbounds":[{"tag":"proxy","protocol":"vless","settings":{"vnext":[{"address":"127.0.0.1","port":ports[t],"users":[account]}]},"streamSettings":stream(t,False)},{"tag":"direct","protocol":"freedom","settings":fixture_freedom(direct_port)}],"routing":{"rules":[{"type":"field","port":str(direct_port),"outboundTag":"direct"}]}},local)
    def verify():
        print("Checking proxied echo", flush=True)
        with socks(local,echo) as s:
            s.sendall(b"PING")
            assert exact(s,10)==b"127.0.0.2\n"
        print("Checking direct routing", flush=True)
        with socks(local,direct_port) as s:
            s.sendall(b"PING")
            assert exact(s,10)==b"127.0.0.1\n"
        print("Checking DNS over TCP", flush=True)
        with socks(local,dns) as s:
            q=b"\x12\x34\x01\x00\x00\x01\x00\x00\x00\x00\x00\x00\x04test\x05local\x00\x00\x01\x00\x01"
            s.sendall(struct.pack("!H",len(q))+q)
            a=exact(s,struct.unpack("!H",exact(s,2))[0])
            assert a[:4]==b"\x12\x34\x81\x80" and a[-4:]==b"\x7f\x00\x00\x01"
    def broken():
        try:
            with socks(local,echo) as s:
                s.sendall(b"PING")
                exact(s,10)
        except (OSError,EOFError): return
        raise AssertionError("traffic survived disabled transport")
    tcp=server("tcp")
    http=server("xhttp")
    c=client("tcp")
    print("Verify active transport", flush=True)
    verify()
    stop(tcp)
    broken()
    stop(c)
    c=client("xhttp")
    verify()
    tcp=server("tcp")
    stop(http)
    broken()
    stop(c)
    c=client("tcp")
    verify()
    stop(c)
    try:
        with socket.create_connection(("127.0.0.1",local),timeout=1): pass
    except OSError: pass
    else: raise AssertionError("client still listening after STOP")
    print("PASS: real TCP Vision / XHTTP / TCP, DNS over TCP, direct routing, controlled outage and process STOP")
