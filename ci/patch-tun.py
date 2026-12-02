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
