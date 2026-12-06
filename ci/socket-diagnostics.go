package libXray

import (
 "fmt"
 "bytes"
 "runtime"
 "runtime/pprof"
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

// NativeRuntimeSnapshot reports Go goroutines and runtime-created OS threads.
// threadcreate is cumulative, not a count of currently live threads.
func NativeRuntimeSnapshot() string {
 var out bytes.Buffer
 fmt.Fprintf(&out, "goroutines=%d gomaxprocs=%d\n", runtime.NumGoroutine(), runtime.GOMAXPROCS(0))
 for _, name := range []string{"goroutine", "threadcreate"} {
  if profile := pprof.Lookup(name); profile != nil {
   fmt.Fprintf(&out, "profile=%s count=%d\n", name, profile.Count())
   if err := profile.WriteTo(&out, 1); err != nil { fmt.Fprintf(&out, "profile_error=%v\n", err) }
  }
 }
 return out.String()
}
