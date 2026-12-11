// Netplay test relay (device side): bridges UDP (to the ENet/lobby server
// inside this device) over a TCP stream (tunneled to the Windows host via
// `adb reverse`).
//
// Usage: relay <udp_target_ip> <udp_target_port> <tcp_host> <tcp_port>
//
//   TCP side (adb reverse):  device 127.0.0.1:<tcp_port>  <->  host <tcp_port>
//   UDP side:                device <udp_target_ip>:<udp_target_port>  (the app)
//
// TCP framing: [u16 BE length][payload]; a length of 0 is a keepalive.
//
// v3 (symmetric relay): the Windows relay now fans every UDP datagram out to
// ALL connected bridges (both emulator instances), so either device can be
// the host. Datagrams injected into this device while nothing listens on the
// app port are harmless, but the kernel may surface ICMP errors on the UDP
// socket — those must never kill the bridge. Per-datagram logging is also
// gone (it flooded relayA.log and cost latency).
//
// v3 keepalive is TIMER-BASED, not idle-based: with fan-out traffic flowing
// one way (Windows -> here), poll never goes idle and an idle-based keepalive
// would never fire — the Windows relay then kills the bridge after 12s of
// TCP silence. Now a keepalive goes out every ~4s regardless of traffic.
#include <arpa/inet.h>
#include <errno.h>
#include <netinet/in.h>
#include <poll.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <sys/time.h>
#include <unistd.h>

static int make_udp(void)
{
    int fd = socket(AF_INET, SOCK_DGRAM, 0);
    if (fd < 0) { perror("udp socket"); return -1; }
    struct sockaddr_in addr;
    memset(&addr, 0, sizeof(addr));
    addr.sin_family = AF_INET;
    addr.sin_addr.s_addr = htonl(INADDR_ANY);
    addr.sin_port = 0; // ephemeral
    if (bind(fd, (struct sockaddr*)&addr, sizeof(addr)) < 0) { perror("udp bind"); return -1; }
    return fd;
}

static int tcp_connect(const char* host, int port)
{
    int fd = socket(AF_INET, SOCK_STREAM, 0);
    if (fd < 0) return -1;
    int ka = 1;
    setsockopt(fd, SOL_SOCKET, SO_KEEPALIVE, &ka, sizeof(ka));
    struct sockaddr_in addr;
    memset(&addr, 0, sizeof(addr));
    addr.sin_family = AF_INET;
    addr.sin_port = htons((unsigned short)port);
    if (inet_pton(AF_INET, host, &addr.sin_addr) != 1) { close(fd); return -1; }
    if (connect(fd, (struct sockaddr*)&addr, sizeof(addr)) < 0) { close(fd); return -1; }
    int one = 1;
    setsockopt(fd, IPPROTO_TCP, 1 /* TCP_NODELAY */, &one, sizeof(one));
    return fd;
}

int main(int argc, char** argv)
{
    if (argc != 5) { fprintf(stderr, "usage: %s <udp_ip> <udp_port> <tcp_host> <tcp_port>\n", argv[0]); return 1; }
    signal(SIGPIPE, SIG_IGN);
    const char* udp_ip = argv[1];
    int udp_port = atoi(argv[2]);
    const char* tcp_host = argv[3];
    int tcp_port = atoi(argv[4]);

    struct sockaddr_in app_addr;
    memset(&app_addr, 0, sizeof(app_addr));
    app_addr.sin_family = AF_INET;
    app_addr.sin_port = htons((unsigned short)udp_port);
    if (inet_pton(AF_INET, udp_ip, &app_addr.sin_addr) != 1) { fprintf(stderr, "bad udp ip\n"); return 1; }

    int udp_fd = make_udp();
    if (udp_fd < 0) return 1;

    static unsigned char buf[65536];

    for (;;) {
        int tcp_fd = -1;
        while (tcp_fd < 0) {
            tcp_fd = tcp_connect(tcp_host, tcp_port);
            if (tcp_fd < 0) { fprintf(stderr, "tcp connect to %s:%d failed (%s), retry in 1s\n", tcp_host, tcp_port, strerror(errno)); sleep(1); }
        }
        fprintf(stderr, "connected to tcp %s:%d\n", tcp_host, tcp_port);

        // TCP reader state (a single datagram can arrive split across reads).
        unsigned int pending = 0, have = 0;
        unsigned char lenbuf[2];
        unsigned int len_have = 0;
        time_t last_sent = time(NULL);

        struct pollfd fds[2];
        for (;;) {
            fds[0].fd = udp_fd;  fds[0].events = POLLIN;
            fds[1].fd = tcp_fd;  fds[1].events = POLLIN;
            int rc = poll(fds, 2, 500);
            if (rc < 0) { if (errno == EINTR) continue; break; }

            if (fds[1].revents & (POLLHUP | POLLERR)) break;

            if (fds[0].revents & POLLIN) {
                struct sockaddr_in from;
                socklen_t fromlen = sizeof(from);
                ssize_t n = recvfrom(udp_fd, buf + 2, sizeof(buf) - 2, 0, (struct sockaddr*)&from, &fromlen);
                if (n < 0)
                {
                    // Transient conditions (e.g. ECONNREFUSED after injecting a
                    // datagram into a port with no listener while this device
                    // is not the host) must never take the bridge down.
                    if (errno == ECONNREFUSED || errno == EAGAIN ||
                        errno == EWOULDBLOCK || errno == EINTR)
                        continue;
                    break;
                }
                buf[0] = (unsigned char)((n >> 8) & 0xff);
                buf[1] = (unsigned char)(n & 0xff);
                ssize_t off = 0;
                while (off < n + 2) {
                    ssize_t w = send(tcp_fd, buf + off, (size_t)(n + 2 - off), 0);
                    if (w <= 0) { off = -1; break; }
                    off += w;
                }
                if (off < 0) break;
                last_sent = time(NULL);
            }

            if (fds[1].revents & POLLIN) {
                for (;;) {
                    if (len_have < 2) {
                        ssize_t n = recv(tcp_fd, lenbuf + len_have, 2 - len_have, MSG_DONTWAIT);
                        if (n <= 0) { if (n < 0 && (errno == EAGAIN || errno == EWOULDBLOCK)) break; goto tcp_dead; }
                        len_have += (unsigned int)n;
                        if (len_have < 2) break;
                        pending = ((unsigned int)lenbuf[0] << 8) | lenbuf[1];
                        have = 0;
                        if (pending == 0) { len_have = 0; continue; } // keepalive
                        if (pending > sizeof(buf)) goto tcp_dead;
                    }
                    while (have < pending) {
                        ssize_t n = recv(tcp_fd, buf + have, pending - have, MSG_DONTWAIT);
                        if (n <= 0) { if (n < 0 && (errno == EAGAIN || errno == EWOULDBLOCK)) break; goto tcp_dead; }
                        have += (unsigned int)n;
                    }
                    if (have < pending) break;
                    // Inject into the app. Failure here (no listener) is fine.
                    if (sendto(udp_fd, buf, pending, 0, (struct sockaddr*)&app_addr, sizeof(app_addr)) < 0)
                    {
                    }
                    len_have = 0;
                    pending = 0;
                    have = 0;
                }
            }

            // Timer-based keepalive: fires every ~4s even when fan-out
            // traffic keeps the UDP side busy, so the Windows relay's 12s
            // read timeout never sees silence on a healthy bridge.
            if (time(NULL) - last_sent >= 4) {
                static const unsigned char z[2] = {0, 0};
                if (send(tcp_fd, z, 2, 0) != 2) break;
                last_sent = time(NULL);
            }
            continue;

        tcp_dead:
            break;
        }
        fprintf(stderr, "tcp connection lost, reconnecting\n");
        if (tcp_fd >= 0) close(tcp_fd);
        sleep(1);
    }
}
