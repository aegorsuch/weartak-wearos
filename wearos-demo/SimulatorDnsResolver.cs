using System;
using System.Collections.Generic;
using System.IO;
using System.Net;
using System.Net.Sockets;
using System.Runtime.InteropServices;
using System.Threading;

internal sealed class SimulatorDnsResolver : IDisposable
{
    internal readonly string ListenAddress;
    private readonly Socket udp;
    private readonly Socket tcp;
    private readonly string alias;
    private readonly Func<IPAddress[]> upstreamProvider;
    private readonly Semaphore slots = new Semaphore(32, 32);
    private volatile bool stopping;
    private int dnsFailureReported;

    internal SimulatorDnsResolver(string alias) : this(alias, 53, SystemDnsServers) { }

    internal SimulatorDnsResolver(string localAlias, int port, IPAddress[] dnsServers)
        : this(localAlias, port, delegate { return dnsServers; }) { }

    internal SimulatorDnsResolver(string localAlias, int port, Func<IPAddress[]> dnsServers)
    {
        alias = localAlias;
        upstreamProvider = dnsServers;
        for (int lastOctet = 2; lastOctet <= 16; lastOctet++)
        {
            string address = "127.0.0." + lastOctet;
            Socket candidateUdp = new Socket(AddressFamily.InterNetwork, SocketType.Dgram, ProtocolType.Udp);
            Socket candidateTcp = new Socket(AddressFamily.InterNetwork, SocketType.Stream, ProtocolType.Tcp);
            try
            {
                candidateUdp.ExclusiveAddressUse = true;
                candidateTcp.ExclusiveAddressUse = true;
                candidateUdp.Bind(new IPEndPoint(IPAddress.Parse(address), port));
                candidateTcp.Bind(new IPEndPoint(IPAddress.Parse(address), port));
                candidateTcp.Listen(32);
                udp = candidateUdp;
                tcp = candidateTcp;
                ListenAddress = address;
                new Thread(UdpLoop) { IsBackground = true }.Start();
                new Thread(TcpLoop) { IsBackground = true }.Start();
                return;
            }
            catch (SocketException error)
            {
                candidateUdp.Dispose();
                candidateTcp.Dispose();
                if (error.SocketErrorCode != SocketError.AddressAlreadyInUse) throw;
            }
            catch
            {
                candidateUdp.Dispose();
                candidateTcp.Dispose();
                throw;
            }
        }
        throw new InvalidOperationException("No local DNS address is available for the simulator.");
    }

    public void Dispose()
    {
        stopping = true;
        udp.Close();
        tcp.Close();
    }

    private void UdpLoop()
    {
        byte[] buffer = new byte[65535];
        while (!stopping)
        {
            EndPoint peer = new IPEndPoint(IPAddress.Any, 0);
            int count;
            try { count = udp.ReceiveFrom(buffer, ref peer); }
            catch (ObjectDisposedException) { if (stopping) return; throw; }
            catch (SocketException) { if (stopping) return; throw; }
            if (!slots.WaitOne(0)) continue;
            byte[] query = new byte[count];
            Buffer.BlockCopy(buffer, 0, query, 0, count);
            EndPoint destination = peer;
            ThreadPool.QueueUserWorkItem(delegate {
                try
                {
                    byte[] answer = Resolve(query, false);
                    if (answer != null && !stopping) udp.SendTo(answer, destination);
                }
                catch (ObjectDisposedException) { if (!stopping) throw; }
                catch (SocketException) { if (!stopping) Console.Error.WriteLine("Simulator DNS response failed."); }
                finally { slots.Release(); }
            });
        }
    }

    private void TcpLoop()
    {
        while (!stopping)
        {
            Socket client;
            try { client = tcp.Accept(); }
            catch (ObjectDisposedException) { if (stopping) return; throw; }
            catch (SocketException) { if (stopping) return; throw; }
            if (!slots.WaitOne(0)) { client.Close(); continue; }
            ThreadPool.QueueUserWorkItem(delegate {
                using (client)
                {
                    try
                    {
                        client.ReceiveTimeout = 3000;
                        client.SendTimeout = 3000;
                        byte[] query = ReadFrame(client);
                        byte[] answer = Resolve(query, true);
                        if (answer != null) WriteFrame(client, answer);
                    }
                    catch (IOException) { Console.Error.WriteLine("Simulator DNS TCP request failed."); }
                    catch (SocketException) { if (!stopping) Console.Error.WriteLine("Simulator DNS TCP request failed."); }
                    finally { slots.Release(); }
                }
            });
        }
    }

    private byte[] Resolve(byte[] query, bool viaTcp)
    {
        byte[] local = LocalAnswer(query);
        if (local != null) return local;
        IPAddress[] upstreams;
        try { upstreams = upstreamProvider(); }
        catch (InvalidOperationException)
        {
            ReportDnsUnavailable();
            return FailureAnswer(query);
        }
        List<IPAddress> usable = new List<IPAddress>();
        foreach (IPAddress server in upstreams)
            if (!server.Equals(IPAddress.Parse(ListenAddress))) usable.Add(server);
        if (usable.Count == 0)
        {
            ReportDnsUnavailable();
            return FailureAnswer(query);
        }
        Interlocked.Exchange(ref dnsFailureReported, 0);
        foreach (IPAddress server in usable)
        {
            try
            {
                using (Socket socket = new Socket(server.AddressFamily,
                    viaTcp ? SocketType.Stream : SocketType.Dgram, viaTcp ? ProtocolType.Tcp : ProtocolType.Udp))
                {
                    socket.ReceiveTimeout = 1500;
                    socket.SendTimeout = 1500;
                    IAsyncResult pending = socket.BeginConnect(new IPEndPoint(server, 53), null, null);
                    using (pending.AsyncWaitHandle)
                    {
                        if (!pending.AsyncWaitHandle.WaitOne(1500)) continue;
                        socket.EndConnect(pending);
                    }
                    byte[] answer;
                    if (viaTcp)
                    {
                        WriteFrame(socket, query);
                        answer = ReadFrame(socket);
                    }
                    else
                    {
                        socket.Send(query);
                        byte[] buffer = new byte[65535];
                        int count = socket.Receive(buffer);
                        answer = new byte[count];
                        Buffer.BlockCopy(buffer, 0, answer, 0, count);
                    }
                    if (query.Length >= 2 && answer.Length >= 12 &&
                        answer[0] == query[0] && answer[1] == query[1] &&
                        (answer[2] & 0x80) != 0) return answer;
                }
            }
            catch (SocketException) { }
            catch (IOException) { }
        }
        return FailureAnswer(query);
    }

    private void ReportDnsUnavailable()
    {
        if (Interlocked.Exchange(ref dnsFailureReported, 1) == 0)
            Console.Error.WriteLine("Simulator DNS cannot read an available host DNS server.");
    }

    private static byte[] FailureAnswer(byte[] query)
    {
        if (query.Length < 12) return null;
        byte[] failure = (byte[])query.Clone();
        failure[2] = (byte)((failure[2] & 0x79) | 0x80);
        failure[3] = 0x82;
        return failure;
    }

    private byte[] LocalAnswer(byte[] query)
    {
        if (query.Length < 17 || (query[2] & 0xf8) != 0 ||
            query[4] != 0 || query[5] != 1) return null;
        int pos = 12;
        List<string> labels = new List<string>();
        while (pos < query.Length)
        {
            int length = query[pos++];
            if (length == 0) break;
            if (length > 63 || pos + length > query.Length) return null;
            labels.Add(System.Text.Encoding.ASCII.GetString(query, pos, length));
            pos += length;
        }
        if (pos + 4 > query.Length ||
            !String.Equals(String.Join(".", labels.ToArray()), alias, StringComparison.OrdinalIgnoreCase) ||
            query[pos + 2] != 0 || query[pos + 3] != 1) return null;
        bool ipv4 = query[pos] == 0 && query[pos + 1] == 1;
        int questionEnd = pos + 4;
        byte[] answer = new byte[questionEnd + (ipv4 ? 16 : 0)];
        Buffer.BlockCopy(query, 0, answer, 0, questionEnd);
        answer[2] = (byte)(0x80 | (query[2] & 1));
        answer[3] = 0x80;
        answer[6] = 0;
        answer[7] = (byte)(ipv4 ? 1 : 0);
        answer[8] = answer[9] = answer[10] = answer[11] = 0;
        if (ipv4)
        {
            byte[] record = { 0xc0, 0x0c, 0, 1, 0, 1, 0, 0, 0, 30, 0, 4, 10, 0, 2, 2 };
            Buffer.BlockCopy(record, 0, answer, questionEnd, record.Length);
        }
        return answer;
    }

    private static byte[] ReadFrame(Socket socket)
    {
        byte[] prefix = ReadExact(socket, 2);
        int size = prefix[0] * 256 + prefix[1];
        if (size < 12) throw new IOException("Invalid DNS frame length.");
        return ReadExact(socket, size);
    }

    private static byte[] ReadExact(Socket socket, int count)
    {
        byte[] bytes = new byte[count];
        int offset = 0;
        while (offset < count)
        {
            int received = socket.Receive(bytes, offset, count - offset, SocketFlags.None);
            if (received == 0) throw new IOException("DNS connection closed.");
            offset += received;
        }
        return bytes;
    }

    private static void WriteFrame(Socket socket, byte[] bytes)
    {
        byte[] frame = new byte[bytes.Length + 2];
        frame[0] = (byte)(bytes.Length >> 8);
        frame[1] = (byte)bytes.Length;
        Buffer.BlockCopy(bytes, 0, frame, 2, bytes.Length);
        int offset = 0;
        while (offset < frame.Length)
        {
            int sent = socket.Send(frame, offset, frame.Length - offset, SocketFlags.None);
            if (sent == 0) throw new IOException("DNS connection closed.");
            offset += sent;
        }
    }

    private static IPAddress[] SystemDnsServers()
    {
        uint size = 0;
        if (GetNetworkParams(IntPtr.Zero, ref size) != 111 || size == 0 || size > 1024 * 1024)
            throw new InvalidOperationException("Cannot read host DNS configuration.");
        IntPtr memory = Marshal.AllocHGlobal((int)size);
        List<IPAddress> result = new List<IPAddress>();
        try
        {
            if (GetNetworkParams(memory, ref size) != 0)
                throw new InvalidOperationException("Cannot read host DNS configuration.");
            FixedInfo info = (FixedInfo)Marshal.PtrToStructure(memory, typeof(FixedInfo));
            IpAddressString entry = info.DnsServerList;
            for (int i = 0; i < 64; i++)
            {
                IPAddress address;
                if (IPAddress.TryParse(entry.Address, out address) &&
                    !address.Equals(IPAddress.Any) && !result.Contains(address)) result.Add(address);
                if (entry.Next == IntPtr.Zero) break;
                entry = (IpAddressString)Marshal.PtrToStructure(entry.Next, typeof(IpAddressString));
            }
        }
        finally { Marshal.FreeHGlobal(memory); }
        return result.ToArray();
    }

    [DllImport("iphlpapi.dll")]
    private static extern uint GetNetworkParams(IntPtr info, ref uint size);

    [StructLayout(LayoutKind.Sequential, CharSet = CharSet.Ansi)]
    private struct IpAddressString
    {
        public IntPtr Next;
        [MarshalAs(UnmanagedType.ByValTStr, SizeConst = 16)] public string Address;
        [MarshalAs(UnmanagedType.ByValTStr, SizeConst = 16)] public string Mask;
        public uint Context;
    }

    [StructLayout(LayoutKind.Sequential, CharSet = CharSet.Ansi)]
    private struct FixedInfo
    {
        [MarshalAs(UnmanagedType.ByValTStr, SizeConst = 132)] public string HostName;
        [MarshalAs(UnmanagedType.ByValTStr, SizeConst = 132)] public string DomainName;
        public IntPtr CurrentDnsServer;
        public IpAddressString DnsServerList;
        public uint NodeType;
        [MarshalAs(UnmanagedType.ByValTStr, SizeConst = 260)] public string ScopeId;
        public uint EnableRouting;
        public uint EnableProxy;
        public uint EnableDns;
    }
}
