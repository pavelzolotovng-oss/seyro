"""Apply the Android TUN ownership fix to the pinned Xray source."""
import pathlib
import sys

path = pathlib.Path(sys.argv[1]) / "proxy/tun/tun_android.go"
source = path.read_text()
start = source.index("\terr = unix.SetNonblock(fd, true)")
end = source.index("\n\treturn &AndroidTun", start)
old = source[start:end]
assert "_ = unix.Close(fd)" in old and "unix.F_DUPFD_CLOEXEC" in old
replacement = """\tif err != nil {
\t\treturn nil, err
\t}
\tfd, err = duplicateAndroidTun(fd, unix.SetNonblock)
\tif err != nil {
\t\treturn nil, err
\t}
"""
source = source[:start] + replacement + source[end:]
source += """
// Only the duplicate is owned by native code; the caller retains its fd.
func duplicateAndroidTun(fd int, setNonblock func(int, bool) error) (int, error) {
    dup, err := unix.FcntlInt(uintptr(fd), unix.F_DUPFD_CLOEXEC, 0)
    if err != nil {
        return -1, err
    }
    if err := setNonblock(dup, true); err != nil {
        _ = unix.Close(dup)
        return -1, err
    }
    return dup, nil
}
"""
path.write_text(source)
path.with_name("tun_android_ownership_test.go").write_text("""//go:build android

package tun

import (
    "testing"
    "golang.org/x/sys/unix"
)

func TestAndroidTunOwnership(t *testing.T) {
    var fds [2]int
    if err := unix.Pipe(fds[:]); err != nil { t.Fatal(err) }
    defer unix.Close(fds[0])
    defer unix.Close(fds[1])
    failed := -1
    _, err := duplicateAndroidTun(fds[0], func(fd int, _ bool) error {
        failed = fd
        return unix.EIO
    })
    if err != unix.EIO { t.Fatalf("unexpected error: %v", err) }
    if _, err := unix.FcntlInt(uintptr(fds[0]), unix.F_GETFD, 0); err != nil { t.Fatal("original closed", err) }
    if _, err := unix.FcntlInt(uintptr(failed), unix.F_GETFD, 0); err != unix.EBADF { t.Fatal("duplicate leaked", err) }
    dup, err := duplicateAndroidTun(fds[0], unix.SetNonblock)
    if err != nil { t.Fatal(err) }
    if dup == fds[0] { t.Fatal("not duplicated") }
    unix.Close(dup)
    if _, err := unix.FcntlInt(uintptr(fds[0]), unix.F_GETFD, 0); err != nil { t.Fatal("original closed", err) }
}
""")
