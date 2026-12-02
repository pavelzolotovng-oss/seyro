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
