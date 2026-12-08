#ifndef SEYRO_PACKET_PROBE_H
#define SEYRO_PACKET_PROBE_H
#include <stddef.h>
#include <stdint.h>
/* Offline classification only; no sockets or packet mutation. */
enum packet_kind { PACKET_INVALID, PACKET_UNSUPPORTED, PACKET_TCP, PACKET_UDP };
enum packet_kind packet_probe(const uint8_t *data, size_t size);
#endif
