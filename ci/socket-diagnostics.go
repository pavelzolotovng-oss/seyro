package libXray

import (
 "fmt"
 "golang.org/x/sys/unix"
)

// InspectSocket borrows fd and owns only its temporary duplicate.
func InspectSocket(fd int64) string {
 dup, err := unix.FcntlInt(uintptr(fd), unix.F_DUPFD_CLOEXEC, 0)
 if err != nil { return fmt.Sprintf("dup_error=%v", err) }
 defer unix.Close(dup)
 domain, de := unix.GetsockoptInt(dup, unix.SOL_SOCKET, unix.SO_DOMAIN)
 kind, te := unix.GetsockoptInt(dup, unix.SOL_SOCKET, unix.SO_TYPE)
 local, le := unix.Getsockname(dup)
 peer, pe := unix.Getpeername(dup)
 return fmt.Sprintf("domain=%d(%v) type=%d(%v) local=%+v(%v) peer=%+v(%v)", domain,de,kind,te,local,le,peer,pe)
}
