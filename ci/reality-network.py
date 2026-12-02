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
        assert h[3]==1
        exact(s,6)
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
        try:
            with socket.create_connection(("127.0.0.1",p),timeout=.1): return
        except OSError: time.sleep(.1)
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
    target=subprocess.Popen(["openssl","s_server","-accept",f"127.0.0.1:{tls}","-cert",str(root/"cert"),"-key",str(root/"key"),"-tls1_3","-alpn","h2,http/1.1","-www","-quiet"],stdin=subprocess.DEVNULL)
    stack.callback(stop,target)
    wait_port(tls,target)
    # Generate raw X25519 keys using OpenSSL; DER ends with the 32-byte key.
    import base64
    priv=subprocess.check_output(["openssl","genpkey","-algorithm","X25519","-outform","DER"])
    pub=subprocess.check_output(["openssl","pkey","-inform","DER","-pubout","-outform","DER"],input=priv)
    enc=lambda b:base64.urlsafe_b64encode(b[-32:]).decode().rstrip("=")
    user=str(uuid.uuid4())
    ports={t:port() for t in ("tcp","xhttp")}
    local=port()
    def stream(t,server):
        reality={"target":f"127.0.0.1:{tls}","serverNames":["fixture.test"],"privateKey":enc(priv),"shortIds":["abcd"]} if server else {"serverName":"fixture.test","fingerprint":"chrome","publicKey":enc(pub),"shortId":"abcd","spiderX":"/"}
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
    def server(t):
        account={"id":user}
        if t=="tcp": account["flow"]="xtls-rprx-vision"
        return launch("server-"+t,{"inbounds":[{"listen":"127.0.0.1","port":ports[t],"protocol":"vless","settings":{"clients":[account],"decryption":"none"},"streamSettings":stream(t,True)}],"outbounds":[{"protocol":"freedom","sendThrough":"127.0.0.2"}]},ports[t])
    def client(t):
        account={"id":user,"encryption":"none"}
        if t=="tcp": account["flow"]="xtls-rprx-vision"
        return launch("client",{"inbounds":[{"listen":"127.0.0.1","port":local,"protocol":"socks","settings":{"auth":"noauth"}}],"outbounds":[{"tag":"proxy","protocol":"vless","settings":{"vnext":[{"address":"127.0.0.1","port":ports[t],"users":[account]}]},"streamSettings":stream(t,False)},{"tag":"direct","protocol":"freedom"}],"routing":{"rules":[{"type":"field","port":str(direct_port),"outboundTag":"direct"}]}},local)
    def verify():
        with socks(local,echo) as s:
            s.sendall(b"PING")
            assert exact(s,10)==b"127.0.0.2\n"
        with socks(local,direct_port) as s:
            s.sendall(b"PING")
            assert exact(s,10)==b"127.0.0.1\n"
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
