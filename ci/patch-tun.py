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
