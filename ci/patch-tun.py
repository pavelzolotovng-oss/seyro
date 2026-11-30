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
