using System.Buffers.Binary;
using System.Net.Sockets;
using System.Text;
using System.Text.RegularExpressions;

namespace M6ModPc.Adb;

public class AdbException : Exception
{
    public AdbException(string message) : base(message) { }
}

public sealed class AdbClient : IDisposable
{
    private const int CMD_CNXN = 0x4e584e43;
    private const int CMD_AUTH = 0x48545541;
    private const int CMD_OPEN = 0x4e45504f;
    private const int CMD_OKAY = 0x59414b4f;
    private const int CMD_CLSE = 0x45534c43;
    private const int CMD_WRTE = 0x45545257;
    private const int AUTH_TOKEN = 1;
    private const int AUTH_SIGNATURE = 2;
    private const int AUTH_RSAPUBLICKEY = 3;
    private const int VERSION = 0x01000000;
    private const int MAX_PAYLOAD = 4096;

    private readonly object _lock = new();
    private TcpClient _tcp;
    private NetworkStream _stream;
    private int _nextId = 1;

    public string Host { get; set; } = "192.168.1.50";
    public int Port { get; set; } = 5555;

    public bool IsConnected => _tcp != null && _tcp.Connected && _stream != null;

    private sealed class Packet
    {
        public int Command;
        public int Arg0;
        public int Arg1;
        public byte[] Data;
    }

    public void Connect(int timeoutMs = 6000)
    {
        lock (_lock)
        {
            CloseUnlocked();
            var tcp = new TcpClient();
            try
            {
                var task = tcp.ConnectAsync(Host, Port);
                if (!task.Wait(timeoutMs))
                {
                    tcp.Dispose();
                    throw new AdbException("Таймаут подключения");
                }
            }
            catch (AdbException)
            {
                throw;
            }
            catch (Exception ex)
            {
                tcp.Dispose();
                var reason = ex.InnerException?.Message ?? ex.Message;
                throw new AdbException("Не удалось подключиться: " + reason);
            }

            tcp.ReceiveTimeout = timeoutMs;
            tcp.SendTimeout = timeoutMs;
            _tcp = tcp;
            _stream = tcp.GetStream();

            WritePacket(CMD_CNXN, VERSION, MAX_PAYLOAD, Encoding.UTF8.GetBytes("host::\0"));

            bool sentSignature = false;
            var deadline = DateTime.UtcNow.AddSeconds(120);
            while (true)
            {
                if (DateTime.UtcNow > deadline) throw new AdbException("Истекло время ожидания ADB");
                var p = ReadPacket();
                if (p.Command == CMD_CNXN) return;
                if (p.Command == CMD_AUTH && p.Arg0 == AUTH_TOKEN)
                {
                    if (!sentSignature)
                    {
                        WritePacket(CMD_AUTH, AUTH_SIGNATURE, 0, AdbCrypto.SignToken(p.Data));
                        sentSignature = true;
                    }
                    else
                    {
                        var payload = Encoding.UTF8.GetBytes(AdbCrypto.PublicKeyForAdb() + "\0");
                        WritePacket(CMD_AUTH, AUTH_RSAPUBLICKEY, 0, payload);
                        tcp.ReceiveTimeout = 90000;
                    }
                }
            }
        }
    }

    public void Close()
    {
        lock (_lock)
        {
            CloseUnlocked();
        }
    }

    private void CloseUnlocked()
    {
        try { _stream?.Dispose(); } catch { }
        try { _tcp?.Dispose(); } catch { }
        _stream = null;
        _tcp = null;
    }

    public void Dispose() => Close();

    private void ReadExact(byte[] buf, int offset, int count)
    {
        var stream = _stream ?? throw new AdbException("Нет соединения");
        while (count > 0)
        {
            var n = stream.Read(buf, offset, count);
            if (n <= 0) throw new AdbException("Соединение закрыто");
            offset += n;
            count -= n;
        }
    }

    private Packet ReadPacket()
    {
        var header = new byte[24];
        ReadExact(header, 0, 24);
        var cmd = BinaryPrimitives.ReadInt32LittleEndian(header.AsSpan(0));
        var a0 = BinaryPrimitives.ReadInt32LittleEndian(header.AsSpan(4));
        var a1 = BinaryPrimitives.ReadInt32LittleEndian(header.AsSpan(8));
        var len = BinaryPrimitives.ReadInt32LittleEndian(header.AsSpan(12));
        if (len < 0 || len > 4 * 1024 * 1024) throw new AdbException("Некорректный пакет ADB");
        var data = new byte[len];
        if (len > 0) ReadExact(data, 0, len);
        return new Packet { Command = cmd, Arg0 = a0, Arg1 = a1, Data = data };
    }

    private void WritePacket(int command, int arg0, int arg1, byte[] data)
    {
        var stream = _stream ?? throw new AdbException("Нет соединения");
        int checksum = 0;
        foreach (var b in data) checksum += b;
        var header = new byte[24];
        BinaryPrimitives.WriteInt32LittleEndian(header.AsSpan(0), command);
        BinaryPrimitives.WriteInt32LittleEndian(header.AsSpan(4), arg0);
        BinaryPrimitives.WriteInt32LittleEndian(header.AsSpan(8), arg1);
        BinaryPrimitives.WriteInt32LittleEndian(header.AsSpan(12), data.Length);
        BinaryPrimitives.WriteInt32LittleEndian(header.AsSpan(16), checksum);
        BinaryPrimitives.WriteInt32LittleEndian(header.AsSpan(20), ~command);
        stream.Write(header, 0, 24);
        if (data.Length > 0) stream.Write(data, 0, data.Length);
        stream.Flush();
    }

    private byte[] ExecService(string service, int timeoutMs)
    {
        lock (_lock)
        {
            var tcp = _tcp ?? throw new AdbException("Нет соединения");
            if (_stream == null) throw new AdbException("Нет соединения");
            tcp.ReceiveTimeout = timeoutMs;
            int localId = _nextId++;
            WritePacket(CMD_OPEN, localId, 0, Encoding.UTF8.GetBytes(service + "\0"));
            using var ms = new MemoryStream();
            while (true)
            {
                var p = ReadPacket();
                if (p.Command == CMD_WRTE && p.Arg0 == localId)
                {
                    ms.Write(p.Data, 0, p.Data.Length);
                    WritePacket(CMD_OKAY, p.Arg1, localId, Array.Empty<byte>());
                }
                else if (p.Command == CMD_CLSE && p.Arg0 == localId)
                {
                    return ms.ToArray();
                }
            }
        }
    }

    public string Run(string command, int timeoutMs = 8000)
    {
        return Encoding.UTF8.GetString(ExecService("exec:" + command, timeoutMs));
    }

    public byte[] Screencap()
    {
        var bytes = ExecService("exec:screencap -p", 20000);
        if (bytes.Length > 0 && bytes[0] == 0x89) return bytes;
        var shell = ExecService("shell:screencap -p", 20000);
        using var ms = new MemoryStream(shell.Length);
        foreach (var b in shell)
        {
            if (b != (byte)'\r') ms.WriteByte(b);
        }
        return ms.ToArray();
    }

    public (int w, int h)? ScreenSize()
    {
        var output = Run("wm size");
        var m = Regex.Match(output, @"Physical size:\s*(\d+)x(\d+)");
        if (!m.Success) return null;
        return (int.Parse(m.Groups[1].Value), int.Parse(m.Groups[2].Value));
    }

    public void Key(int code) => Run("input keyevent " + code);

    public void Tap(int x, int y) => Run($"input tap {x} {y}");

    public void Swipe(int x1, int y1, int x2, int y2, int durationMs) =>
        Run($"input swipe {x1} {y1} {x2} {y2} {durationMs}");

    public void Text(string value)
    {
        var sb = new StringBuilder();
        foreach (var c in value)
        {
            if (c == ' ') sb.Append("%s");
            else if (c >= 0x21 && c <= 0x7E) sb.Append(c);
        }
        if (sb.Length > 0) Run("input text " + sb);
    }
}
