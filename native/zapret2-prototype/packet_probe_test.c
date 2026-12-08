#include "packet_probe.h"
#include <stdio.h>
#define CHECK(x) do { if (!(x)) { fprintf(stderr, "failed line %d\n", __LINE__); return 1; } } while (0)
int main(void) {
    uint8_t tcp[40] = {0x45,0,0,40};
    tcp[9]=6; tcp[32]=0x50;
    CHECK(packet_probe(tcp,sizeof tcp)==PACKET_TCP);
    for(size_t i=0;i<sizeof tcp;i++) CHECK(packet_probe(tcp,i)==PACKET_INVALID);
    tcp[6]=0x20;
    CHECK(packet_probe(tcp,sizeof tcp)==PACKET_UNSUPPORTED);
    tcp[6]=0; tcp[32]=0x40;
    CHECK(packet_probe(tcp,sizeof tcp)==PACKET_INVALID);
    uint8_t udp[48]={0x60,0,0,0,0,8,17};
    udp[45]=8;
    CHECK(packet_probe(udp,sizeof udp)==PACKET_UDP);
    udp[45]=7;
    CHECK(packet_probe(udp,sizeof udp)==PACKET_INVALID);
    udp[6]=44;
    CHECK(packet_probe(udp,sizeof udp)==PACKET_UNSUPPORTED);
    CHECK(packet_probe(NULL,0)==PACKET_INVALID);
    return 0;
}
