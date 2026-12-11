// Tiny UDP echo server for latency measurement (and later: the netplay
// relay's latency probe endpoint). Echoes every datagram back untouched;
// the client timestamps payloads and computes RTT/jitter/loss.
#include <arpa/inet.h>
#include <netinet/in.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

int main(int argc, char** argv)
{
    int port = argc > 1 ? atoi(argv[1]) : 8801;
    int fd = socket(AF_INET, SOCK_DGRAM, 0);
    if (fd < 0) { perror("socket"); return 1; }
    struct sockaddr_in a;
    memset(&a, 0, sizeof(a));
    a.sin_family = AF_INET;
    a.sin_addr.s_addr = htonl(INADDR_ANY);
    a.sin_port = htons((unsigned short)port);
    if (bind(fd, (struct sockaddr*)&a, sizeof(a)) < 0) { perror("bind"); return 1; }
    fprintf(stderr, "udp-echo listening on 0.0.0.0:%d\n", port);

    unsigned char buf[65536];
    for (;;) {
        struct sockaddr_in from;
        socklen_t fl = sizeof(from);
        ssize_t n = recvfrom(fd, buf, sizeof(buf), 0, (struct sockaddr*)&from, &fl);
        if (n <= 0) continue;
        sendto(fd, buf, (size_t)n, 0, (struct sockaddr*)&from, fl);
    }
}
