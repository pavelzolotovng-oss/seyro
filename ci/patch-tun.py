import pathlib
import sys
p = pathlib.Path(sys.argv[1])
s = p.read_text()
start = s.index("\terr = unix.SetNonblock(fd, true)")
end = s.index("\n\treturn &AndroidTun{", start)
replacement = """\tif err != nil {
\t\treturn nil, err
\t}
\tfd, err = duplicateAndroidTun(fd)
\tif err != nil {
\t\treturn nil, err
\t}
"""
s = s[:start] + replacement + s[end:]
s = s.replace('return "0"', 'return "-1"')
s += """
// The original descriptor belongs to Android. Only our duplicate may be closed.
func duplicateAndroidTun(fd int) (int, error) {
    if fd < 0 { return -1, unix.EBADF }
    dup, err := unix.FcntlInt(uintptr(fd), unix.F_DUPFD_CLOEXEC, 0)
    if err != nil { return -1, err }
    if err = unix.SetNonblock(dup, true); err != nil {
        _ = unix.Close(dup)
        return -1, err
    }
    return dup, nil
}
"""
p.write_text(s)

p.with_name("tun_ownership_android_test.go").write_text("""//go:build android

package tun

import (
    "testing"
    "golang.org/x/sys/unix"
)

func TestBorrowedTunOwnership(t *testing.T) {
    var pipe [2]int
    if err := unix.Pipe(pipe[:]); err != nil { t.Fatal(err) }
    defer unix.Close(pipe[0])
    defer unix.Close(pipe[1])
    dup, err := duplicateAndroidTun(pipe[0])
    if err != nil { t.Fatal(err) }
    if dup == pipe[0] { t.Fatal("descriptor was not duplicated") }
    if err := unix.Close(dup); err != nil { t.Fatal(err) }
    if _, err := unix.FcntlInt(uintptr(pipe[0]), unix.F_GETFD, 0); err != nil {
        t.Fatalf("original descriptor closed: %v", err)
    }
    if _, err := duplicateAndroidTun(-1); err == nil { t.Fatal("invalid descriptor accepted") }
}
""")


# Tie detached TUN session contexts to the lifetime of their handler.
handler = p.with_name("handler.go")
h = handler.read_text()
for old, new in [
    ("ctx             context.Context", "ctx             context.Context\n\tcancel          context.CancelFunc"),
    ("t.ctx = core.ToBackgroundDetachedContext(ctx)", "t.ctx, t.cancel = context.WithCancel(core.ToBackgroundDetachedContext(ctx))"),
    ("func (t *Handler) Close() error {", "func (t *Handler) Close() error {\n\tif t.cancel != nil { t.cancel() }"),
]:
    assert h.count(old) == 1, old
    h = h.replace(old, new)
handler.write_text(h)

# A cancelled session must unblock the actual UDP socket read, not only the pipe.
freedom = p.parent.parent / "freedom" / "freedom.go"
h = freedom.read_text()
old = "defer conn.Close()"
assert h.count(old) == 1
h = h.replace(old, old + """
    if destination.Network == net.Network_UDP {
        stopClose := context.AfterFunc(ctx, func() { _ = conn.Close() })
        defer stopClose()
    }
""")
freedom.write_text(h)


# Also unblock UDP reads when the Freedom inactivity timer cancels its own context.
h = freedom.read_text()
old = "if newCtx != nil {\n\t\tctx = newCtx\n\t}\n\n\tif err := task.Run"
assert h.count(old) == 1
h = h.replace(old, """if newCtx != nil {
        ctx = newCtx
    }
    if destination.Network == net.Network_UDP {
        stopIdleClose := context.AfterFunc(ctx, func() { _ = conn.Close() })
        defer stopIdleClose()
    }

    if err := task.Run""")
freedom.write_text(h)


# The upstream periodic activity flag can postpone expiry for another full
# interval. Track actual last activity instead, retaining configured timeouts.
timer = p.parent.parent.parent / "common" / "signal" / "timer.go"
h = timer.read_text()
assert h.count("updated   chan struct{}") == 1
h = h.replace('"github.com/xtls/xray-core/common"\n', '').replace('"github.com/xtls/xray-core/common/task"\n', '')
start = h.index("type ActivityTimer struct")
end = h.index("func CancelAfterInactivity", start)
h = h[:start] + """type ActivityTimer struct {
    mu sync.Mutex
    timer *time.Timer
    last time.Time
    timeout time.Duration
    onTimeout func()
    consumed bool
    generation uint64
}

func (t *ActivityTimer) Update() {
    t.mu.Lock()
    defer t.mu.Unlock()
    if !t.consumed { t.last = time.Now() }
}

func (t *ActivityTimer) expire(generation uint64) {
    t.mu.Lock()
    if t.consumed || generation != t.generation {
        t.mu.Unlock()
        return
    }
    remaining := t.timeout - time.Since(t.last)
    if remaining > 0 {
        t.timer = time.AfterFunc(remaining, func() { t.expire(generation) })
        t.mu.Unlock()
        return
    }
    t.consumed = true
    t.mu.Unlock()
    t.onTimeout()
}

func (t *ActivityTimer) SetTimeout(timeout time.Duration) {
    t.mu.Lock()
    if t.consumed { t.mu.Unlock(); return }
    t.generation++
    generation := t.generation
    if t.timer != nil { t.timer.Stop() }
    if timeout <= 0 {
        t.consumed = true
        t.mu.Unlock()
        t.onTimeout()
        return
    }
    t.timeout = timeout
    t.last = time.Now()
    t.timer = time.AfterFunc(timeout, func() { t.expire(generation) })
    t.mu.Unlock()
}

""" + h[end:]
h = h.replace('"sync/atomic"', '').replace('updated:   make(chan struct{}, 1),', '')
timer.write_text(h)

timer.with_name("seyro_activity_timer_test.go").write_text("""package signal

import (
    "context"
    "sync"
    "sync/atomic"
    "testing"
    "time"
)

func TestSeyroActivityRefresh(t *testing.T) {
    ctx, cancel := context.WithCancel(context.Background())
    defer cancel()
    timer := CancelAfterInactivity(ctx, cancel, 200*time.Millisecond)
    for i := 0; i < 5; i++ {
        time.Sleep(40*time.Millisecond)
        timer.Update()
        if ctx.Err() != nil { t.Fatal("expired during activity") }
    }
    last := time.Now()
    select {
    case <-ctx.Done():
        if time.Since(last) < 190*time.Millisecond { t.Fatal("expired early") }
    case <-time.After(350*time.Millisecond):
        t.Fatal("did not expire after last activity")
    }
}

func TestSeyroActivityConcurrentFinish(t *testing.T) {
    for i := 0; i < 50; i++ {
        var calls atomic.Int32
        done := make(chan struct{})
        timer := CancelAfterInactivity(context.Background(), func() {
            if calls.Add(1) == 1 { close(done) }
        }, time.Millisecond)
        var wg sync.WaitGroup
        for j := 0; j < 20; j++ {
            wg.Add(1)
            go func(j int) {
                defer wg.Done()
                switch j % 3 {
                case 0: timer.Update()
                case 1: timer.SetTimeout(0)
                case 2: timer.SetTimeout(time.Millisecond)
                }
            }(j)
        }
        wg.Wait()
        select {
        case <-done:
        case <-time.After(time.Second): t.Fatal("missing cancellation")
        }
        timer.SetTimeout(0)
        time.Sleep(5*time.Millisecond)
        if calls.Load() != 1 { t.Fatalf("callbacks: %d", calls.Load()) }
    }
}
""")

# Android-only diagnostics: preserve PacketConnWrapper and wrap its owned
# PacketConn, not raw descriptors. No extra FD or background registry.
dialer = p.parent.parent.parent / "transport" / "internet" / "system_dialer.go"
h = dialer.read_text()
old = "PacketConn: packetConn,"
assert h.count(old) == 1
h = h.replace(old, "PacketConn: seyroTracePacketConn(packetConn, destAddr.String()),")
dialer.write_text(h)
dialer.with_name("seyro_udp_trace.go").write_text("""package internet

import (
    "net"
    "os"
    "fmt"
    "sync/atomic"
    "syscall"
    "time"
    "log"
)

type seyroPacketTrace struct {
    net.PacketConn
    id string
    dest string
    last atomic.Int64
}
func (s *seyroPacketTrace) event(event string) {
    log.Printf("SEYRO_UDP_LIFECYCLE inode=%s dest=%q event=%s now_ns=%d last_ns=%d", s.id, s.dest, event, time.Now().UnixNano(), s.last.Load())
}
func seyroTracePacketConn(c net.PacketConn, dest string) net.PacketConn {
    if os.Getenv("SEYRO_UDP_TRACE") != "1" { return c }
    id := "unknown"
    if raw, ok := c.(syscall.Conn); ok {
        if rc, err := raw.SyscallConn(); err == nil {
            _ = rc.Control(func(fd uintptr) {
                if name, err := os.Readlink(fmt.Sprintf("/proc/self/fd/%d", fd)); err == nil { id = name }
            })
        }
    }
    s := &seyroPacketTrace{PacketConn:c, id:id, dest:dest}
    s.last.Store(time.Now().UnixNano())
    s.event("create")
    return s
}
func (s *seyroPacketTrace) ReadFrom(b []byte) (int, net.Addr, error) {
    n, addr, err := s.PacketConn.ReadFrom(b)
    if err == nil { s.last.Store(time.Now().UnixNano()); s.event("read") }
    return n, addr, err
}
func (s *seyroPacketTrace) WriteTo(b []byte, addr net.Addr) (int,error) {
    n, err := s.PacketConn.WriteTo(b,addr)
    if err == nil { s.last.Store(time.Now().UnixNano()); s.event("write") }
    return n,err
}
func (s *seyroPacketTrace) Close() error {
    err := s.PacketConn.Close()
    if err == nil { s.event("close") } else { s.event("close_error") }
    return err
}
func (s *seyroPacketTrace) SeyroEvent(event string) { s.event(event) }
""")
h = freedom.read_text()
h = h.replace("func() { _ = conn.Close() }", 'func() { seyroFreedomEvent(conn, "cancel"); _ = conn.Close() }')
h = h.replace("defer conn.Close()", 'defer conn.Close()\n    seyroFreedomEvent(conn, "freedom_owner")')
h += """
func seyroFreedomEvent(conn net.Conn, event string) {
    if c, ok := conn.(*stat.CounterConnection); ok { conn = c.Connection }
    if c, ok := conn.(*net.PacketConnWrapper); ok {
        if trace, ok := c.PacketConn.(interface { SeyroEvent(string) }); ok { trace.SeyroEvent(event) }
    }
}
"""
freedom.write_text(h)

# All Freedom exit paths share one close operation, even with tracing disabled.
h = freedom.read_text()
old = 'defer conn.Close()'
assert h.count(old) == 1
if '"sync"' not in h:
    h = h.replace('import (', 'import (\n "sync"', 1)
h = h.replace(old, '''closeOwned := sync.OnceValue(func() error { return conn.Close() })
    defer closeOwned()''')
old = 'seyroFreedomEvent(conn, "cancel"); _ = conn.Close()'
assert h.count(old) == 2
h = h.replace(old, 'seyroFreedomEvent(conn, "cancel"); _ = closeOwned()')
freedom.write_text(h)

# Track DNS at the TUN flow boundary, including queued requests.
udp = p.with_name("udp_fullcone.go")
h = udp.read_text()
old = "if !conn.queue.push(data) {"
assert h.count(old) == 2
h = h.replace(old, "if !conn.enqueueDNS(data, dst) {")
assert h.count("queue *packetQueue") == 1
h = h.replace("queue *packetQueue", "queue *packetQueue\n dns seyroDNSState")
assert h.count("err := c.handler.writePacket(b.Bytes(), dst, c.src)") == 1
h = h.replace("err := c.handler.writePacket(b.Bytes(), dst, c.src)", "err := c.writeDNSReply(b.Bytes(), dst)")
assert h.count("err := c.handler.writePacket(p, c.dst, c.src)") == 1
h = h.replace("err := c.handler.writePacket(p, c.dst, c.src)", "err := c.writeDNSReply(p, c.dst)")
udp.write_text(h)
udp.with_name("seyro_dns.go").write_text("""package tun

import (
 "encoding/binary"
 "sync"
 "strings"
 "github.com/xtls/xray-core/common/buf"
 "github.com/xtls/xray-core/common/net"
)

type seyroDNSKey struct {
 dst net.Destination
 id uint16
 question string
}
type seyroDNSState struct {
 mu sync.Mutex
 disabled bool
 pending map[seyroDNSKey]struct{}
}

// Only standard single-question DNS messages with uncompressed questions.
// Unsupported messages retain the original generic UDP lifecycle.
func seyroDNSQuestion(p []byte, dst net.Destination, reply bool) (seyroDNSKey, bool) {
 var k seyroDNSKey
 if dst.Port != 53 || len(p) < 17 || (p[2]&0x80 != 0) != reply ||
 p[2]&0x78 != 0 || binary.BigEndian.Uint16(p[4:6]) != 1 { return k,false }
 i := 12
 for {
  if i >= len(p) || i-12 > 255 { return k,false }
  n := int(p[i]); i++
  if n == 0 { break }
  if n > 63 || i+n > len(p) { return k,false }
  i += n
 }
 if i+4 > len(p) { return k,false }
 k = seyroDNSKey{dst:dst,id:binary.BigEndian.Uint16(p[:2]),question:strings.ToLower(string(p[12:i]))+string(p[i:i+4])}
 return k,true
}
func (s *seyroDNSState) request(p []byte, dst net.Destination) {
 if s.disabled { return }
 k,ok := seyroDNSQuestion(p,dst,false)
 if !ok || len(s.pending)>=1024 { s.disabled=true; s.pending=nil; return }
 if s.pending==nil { s.pending=make(map[seyroDNSKey]struct{}) }
 s.pending[k]=struct{}{}
}
func (s *seyroDNSState) response(p []byte,dst net.Destination) bool {
 if s.disabled { return false }
 k,ok := seyroDNSQuestion(p,dst,true)
 if !ok { return false }
 if _,ok=s.pending[k]; !ok { return false }
 delete(s.pending,k)
 return len(s.pending)==0
}
func (c *udpConn) enqueueDNS(b *buf.Buffer,dst net.Destination) bool {
 c.dns.mu.Lock()
 defer c.dns.mu.Unlock()
 // Register before releasing the lock; a fast reply cannot overtake registration.
 k,ok := seyroDNSQuestion(b.Bytes(),dst,false)
 _ = k
 // queue.push may hand ownership to the reader immediately.
 if !ok { c.dns.disabled=true; c.dns.pending=nil }
 if !c.dns.disabled { c.dns.request(b.Bytes(),dst) }
 if !c.queue.push(b) {
  // Conservatively fall back instead of expiring a flow with dropped packets.
  c.dns.disabled=true; c.dns.pending=nil
  return false
 }
 return true
}
func (c *udpConn) writeDNSReply(b []byte,dst net.Destination) error {
 // Same lock order as HandlePacket: handler then DNS state then queue.
 u:=c.handler
 u.Lock()
 defer u.Unlock()
 c.dns.mu.Lock()
 defer c.dns.mu.Unlock()
 if u.udpConns[c.src]!=c { return nil }
 if err:=u.writePacket(b,dst,c.src); err!=nil { return err }
 if c.dns.response(b,dst) {
  delete(u.udpConns,c.src)
  c.queue.close()
 }
 return nil
}
""")
udp.with_name("seyro_dns_test.go").write_text("""package tun

import (
 "testing"
 "github.com/xtls/xray-core/common/net"
)
func TestSeyroDNSParallelAndRetry(t *testing.T) {
 dst:=net.UDPDestination(net.ParseAddress("1.1.1.1"),53)
 other:=net.UDPDestination(net.ParseAddress("8.8.8.8"),53)
 q:=[]byte{0,1,1,0,0,1,0,0,0,0,0,0,1,'a',0,0,1,0,1}
 q2:=append([]byte(nil),q...); q2[1]=2
 a:=append([]byte(nil),q...); a[2]|=128
 a2:=append([]byte(nil),q2...); a2[2]|=128
 var s seyroDNSState
 s.request(q,dst); s.request(q,dst); s.request(q2,dst)
 if s.response(a,other) || len(s.pending)!=2 { t.Fatal("wrong endpoint accepted") }
 if s.response(a,dst) || len(s.pending)!=1 { t.Fatal("parallel request lost") }
 if s.response(a,dst) { t.Fatal("duplicate response completed flow") }
 if !s.response(a2,dst) { t.Fatal("flow not completed") }
 s.request(q,dst)
 if !s.response(a,dst) { t.Fatal("repeated query failed") }
}
func TestSeyroDNSFallback(t *testing.T) {
 dst:=net.UDPDestination(net.ParseAddress("1.1.1.1"),53)
 var s seyroDNSState
 s.request([]byte{1,2},dst)
 if !s.disabled { t.Fatal("unsupported traffic must retain original lifecycle") }
}
""")
# UDP EOF should not wait for the general inactivity timeout: the TUN flow
# has already delivered its final response and removed its map entry.
h = freedom.read_text()
old = "defer timer.SetTimeout(plcy.Timeouts.DownlinkOnly)"
assert h.count(old) == 1
h = h.replace(old, """defer timer.SetTimeout(plcy.Timeouts.DownlinkOnly)
        defer func() {
            if destination.Network == net.Network_UDP && inbound != nil && inbound.Name == "tun" {
                cancel()
                if newCancel != nil { newCancel() }
                _ = closeOwned()
            }
        }()""")
freedom.write_text(h)
