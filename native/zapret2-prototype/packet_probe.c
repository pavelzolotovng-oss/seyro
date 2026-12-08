#include "packet_probe.h"
static size_t be16(const uint8_t *p) { return ((size_t)p[0] << 8) | p[1]; }
enum packet_kind packet_probe(const uint8_t *p, size_t n) {
    if (!p || !n) return PACKET_INVALID;
    size_t off, end;
    unsigned proto;
    switch (p[0] >> 4) {
    case 4:
        if (n < 20) return PACKET_INVALID;
        off = (p[0] & 15u) * 4u;
        end = be16(p + 2);
        if (off < 20 || end < off || end != n) return PACKET_INVALID;
        if (be16(p + 6) & 0x3fffu) return PACKET_UNSUPPORTED;
        proto = p[9];
        break;
    case 6:
        if (n < 40) return PACKET_INVALID;
        off = 40;
        end = 40 + be16(p + 4);
        if (end != n) return PACKET_INVALID;
        proto = p[6];
        break;
    default: return PACKET_INVALID;
    }
    size_t remaining = end - off;
    if (proto == 6) {
        if (remaining < 20) return PACKET_INVALID;
        size_t header = (p[off + 12] >> 4) * 4u;
        return header >= 20 && header <= remaining ? PACKET_TCP : PACKET_INVALID;
    }
    if (proto == 17) {
        if (remaining < 8 || be16(p + off + 4) != remaining) return PACKET_INVALID;
        return PACKET_UDP;
    }
    return PACKET_UNSUPPORTED;
}
