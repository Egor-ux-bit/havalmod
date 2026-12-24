using System.Buffers.Binary;
using System.Numerics;
using System.Security.Cryptography;

namespace M6ModPc.Adb;

internal static class AdbCrypto
{
    private const int KeyBytes = 256;
    private const int KeyWords = 64;

    private static readonly object Sync = new();
    private static RSA _rsa;

    private static string KeyPath => Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
        "M6ModPc", "adb.key");

    private static RSA GetKey()
    {
        lock (Sync)
        {
            if (_rsa != null) return _rsa;
            Directory.CreateDirectory(Path.GetDirectoryName(KeyPath)!);
            RSA rsa = null;
            if (File.Exists(KeyPath))
            {
                try
                {
                    rsa = RSA.Create();
                    rsa.ImportPkcs8PrivateKey(File.ReadAllBytes(KeyPath), out _);
                }
                catch
                {
                    rsa?.Dispose();
                    rsa = null;
                }
            }
            if (rsa == null)
            {
                rsa = RSA.Create(2048);
                File.WriteAllBytes(KeyPath, rsa.ExportPkcs8PrivateKey());
            }
            _rsa = rsa;
            return rsa;
        }
    }

    public static byte[] SignToken(byte[] token)
    {
        return GetKey().SignData(token, HashAlgorithmName.SHA1, RSASignaturePadding.Pkcs1);
    }

    public static string PublicKeyForAdb()
    {
        var rsa = GetKey();
        var p = rsa.ExportParameters(false);
        var n = new BigInteger(p.Modulus, isUnsigned: true, isBigEndian: true);
        var e = new BigInteger(p.Exponent, isUnsigned: true, isBigEndian: true);

        var two32 = BigInteger.One << 32;
        var inv = ModInverse(n % two32, two32);
        var n0inv = (two32 - inv) & (two32 - 1);

        var r = BigInteger.One << (32 * KeyWords);
        var rr = (r * r) % n;

        var blob = new byte[4 + 4 + KeyBytes + KeyBytes + 4];
        WriteIntLe(blob, 0, KeyWords);
        WriteUIntLe(blob, 4, (uint)(long)n0inv);
        Array.Copy(LittleEndianFixed(n, KeyBytes), 0, blob, 8, KeyBytes);
        Array.Copy(LittleEndianFixed(rr, KeyBytes), 0, blob, 8 + KeyBytes, KeyBytes);
        WriteUIntLe(blob, 8 + KeyBytes + KeyBytes, (uint)e);

        return Convert.ToBase64String(blob) + " m6mod@pc";
    }

    private static BigInteger ModInverse(BigInteger a, BigInteger mod)
    {
        BigInteger t = 0, newT = 1, r = mod, newR = a % mod;
        while (newR != 0)
        {
            var q = r / newR;
            (t, newT) = (newT, t - q * newT);
            (r, newR) = (newR, r - q * newR);
        }
        if (r != 1) throw new InvalidOperationException("Необратимый ключ");
        if (t < 0) t += mod;
        return t;
    }

    private static byte[] LittleEndianFixed(BigInteger value, int size)
    {
        var be = value.ToByteArray(isUnsigned: true, isBigEndian: true);
        var le = new byte[size];
        for (int i = 0; i < size && i < be.Length; i++)
        {
            le[i] = be[be.Length - 1 - i];
        }
        return le;
    }

    private static void WriteIntLe(byte[] buf, int offset, int value)
    {
        BinaryPrimitives.WriteInt32LittleEndian(buf.AsSpan(offset, 4), value);
    }

    private static void WriteUIntLe(byte[] buf, int offset, uint value)
    {
        BinaryPrimitives.WriteUInt32LittleEndian(buf.AsSpan(offset, 4), value);
    }
}
