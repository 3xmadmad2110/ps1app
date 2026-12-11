$src = @'
using System;
using System.Net;
using System.Net.Sockets;
using System.Threading;
using System.Collections.Generic;

// PS1App netplay relay (Windows side) — v2.1 SYMMETRIC.
//
// Bridges the guest's direct UDP (device -> 10.0.2.2:8123) to the host device
// through adb-reverse TCP streams. v1 supported exactly ONE bridge (the last
// TCP client won), which hardwired P1 as the only possible host.
//
// v2: every UDP datagram is fanned out to ALL connected bridges, so whichever
// emulator instance hosts, its bridge receives the packets. Packets injected
// into the non-host device hit a closed port and are dropped by the OS —
// only the real host's ENet/lobby listener accepts them. TCP data arriving
// from any bridge is sent back to the last UDP sender (the guest).
//
// v2.1 hardening:
//  - SIO_UDP_CONNRESET disabled: on Windows, a UDP send that draws an ICMP
//    "port unreachable" makes the NEXT receive throw WSAECONNRESET (10054),
//    which silently killed datagrams and destabilized bridges.
//  - the return send (bridge -> lastSender) is guarded: a dead guest endpoint
//    can no longer take down its TCP bridge thread.
public static class RelayW3 {
    static UdpClient udp;
    static IPEndPoint lastSender = null;
    static readonly object gate = new object();
    static readonly List<NetworkStream> streams = new List<NetworkStream>();
    static long rxCount = 0;

    public static void Run() {
        udp = new UdpClient(8123);
        try {
            // 0x9800000C = SIO_UDP_CONNRESET (int): 0 = never surface ICMP resets
            udp.Client.IOControl(unchecked((int)0x9800000C), new byte[] { 0 }, null);
        } catch (Exception) { }
        new Thread(UdpLoop) { IsBackground = true }.Start();
        var listener = new TcpListener(IPAddress.Loopback, 9000);
        listener.Start();
        Console.WriteLine("relayW v2.1: listening tcp 127.0.0.1:9000, udp 0.0.0.0:8123 (fan-out, symmetric)");
        while (true) {
            TcpClient c = listener.AcceptTcpClient();
            Console.WriteLine("relayW: bridge connected");
            new Thread(() => {
                NetworkStream s = null;
                try {
                    c.NoDelay = true;
                    s = c.GetStream();
                    s.ReadTimeout = 12000; // dead-bridge detection
                    lock (gate) { streams.Add(s); }
                    TcpLoop(s);
                } catch (Exception) { }
                if (s != null) { try { lock (gate) { streams.Remove(s); } } catch (Exception) { } }
                try { c.Close(); } catch (Exception) { }
                Console.WriteLine("relayW: bridge gone, active = " + Count());
            }) { IsBackground = true }.Start();
        }
    }

    static int Count() { lock (gate) { return streams.Count; } }

    static void UdpLoop() {
        var any = new IPEndPoint(IPAddress.Any, 0);
        while (true) {
            try {
                var data = udp.Receive(ref any);
                NetworkStream[] snapshot;
                lock (gate) { lastSender = any; snapshot = streams.ToArray(); }
                if (snapshot.Length == 0) continue;
                long c = Interlocked.Increment(ref rxCount);
                if (c % 2000 == 1)
                    Console.WriteLine("relayW: udp rx " + data.Length + "B from " + any + " (n=" + c + ", bridges=" + snapshot.Length + ")");
                var frame = new byte[data.Length + 2];
                frame[0] = (byte)(data.Length >> 8); frame[1] = (byte)(data.Length & 0xff);
                Array.Copy(data, 0, frame, 2, data.Length);
                foreach (var s in snapshot) {
                    try { s.Write(frame, 0, frame.Length); s.Flush(); } catch (Exception) { }
                }
            } catch (Exception) { /* with CONNRESET off this should not happen; keep looping */ }
        }
    }

    static void TcpLoop(NetworkStream s) {
        var header = new byte[2];
        var buf = new byte[65536];
        while (true) {
            ReadFull(s, header, 2);
            int len = (header[0] << 8) | header[1];
            if (len == 0) continue; // keepalive
            ReadFull(s, buf, len);
            IPEndPoint sendTo;
            lock (gate) { sendTo = lastSender; }
            if (sendTo != null) {
                try { lock (gate) { udp.Send(buf, len, sendTo); } } catch (Exception) { }
            }
        }
    }

    static void ReadFull(NetworkStream s, byte[] b, int n) {
        int off = 0;
        while (off < n) {
            int r;
            try { r = s.Read(b, off, n - off); } catch (System.IO.IOException) { throw new Exception("timeout"); }
            if (r <= 0) throw new Exception("closed");
            off += r;
        }
    }
}
'@
Add-Type -TypeDefinition $src -Language CSharp
[RelayW3]::Run()
