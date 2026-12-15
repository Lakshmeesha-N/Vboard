using System;
using System.Runtime.InteropServices;
using System.Text;

namespace VboardDesktop.Api;

/// <summary>Tokens live only in Windows Credential Manager, never in plain files.
/// This class logs nothing: callers report counts, never secrets.</summary>
internal sealed class AuthStore
{
    private const int CredTypeGeneric = 1;
    private const int CredPersistLocalMachine = 2;

    [StructLayout(LayoutKind.Sequential, CharSet = CharSet.Unicode)]
    private struct Credential
    {
        public int Flags;
        public int Type;
        public string TargetName;
        public string Comment;
        public long LastWritten;
        public int CredentialBlobSize;
        public IntPtr CredentialBlob;
        public int Persist;
        public int AttributeCount;
        public IntPtr Attributes;
        public string TargetAlias;
        public string UserName;
    }

    [DllImport("advapi32.dll", CharSet = CharSet.Unicode, SetLastError = true)]
    private static extern bool CredWriteW(ref Credential credential, int flags);

    [DllImport("advapi32.dll", CharSet = CharSet.Unicode, SetLastError = true)]
    private static extern bool CredReadW(string target, int type, int flags, out IntPtr credential);

    [DllImport("advapi32.dll", CharSet = CharSet.Unicode, SetLastError = true)]
    private static extern bool CredDeleteW(string target, int type, int flags);

    [DllImport("advapi32.dll")]
    private static extern void CredFree(IntPtr buffer);

    public bool HasSession()
    {
        try
        {
            string? refresh = ReadSecret(Config.AuthConfig.RefreshTokenName);
            return !string.IsNullOrEmpty(refresh);
        }
        catch
        {
            return false;
        }
    }

    public bool SaveTokens(string accessToken, string refreshToken)
    {
        try
        {
            if (string.IsNullOrEmpty(accessToken) || string.IsNullOrEmpty(refreshToken))
            {
                return false;
            }

            if (!WriteSecret(Config.AuthConfig.AccessTokenName, accessToken))
            {
                return false;
            }

            if (!WriteSecret(Config.AuthConfig.RefreshTokenName, refreshToken))
            {
                DeleteSecret(Config.AuthConfig.AccessTokenName);
                return false;
            }

            return true;
        }
        catch
        {
            return false;
        }
    }

    public (string? AccessToken, string? RefreshToken) LoadTokens()
    {
        try
        {
            string? access = ReadSecret(Config.AuthConfig.AccessTokenName);
            string? refresh = ReadSecret(Config.AuthConfig.RefreshTokenName);
            if (string.IsNullOrEmpty(access) || string.IsNullOrEmpty(refresh))
            {
                return (null, null);
            }

            return (access, refresh);
        }
        catch
        {
            return (null, null);
        }
    }

    public void Clear()
    {
        try
        {
            DeleteSecret(Config.AuthConfig.AccessTokenName);
        }
        catch
        {
        }

        try
        {
            DeleteSecret(Config.AuthConfig.RefreshTokenName);
        }
        catch
        {
        }
    }

    private static bool WriteSecret(string target, string secret)
    {
        byte[] bytes = Encoding.Unicode.GetBytes(secret);
        IntPtr blob = IntPtr.Zero;
        try
        {
            blob = Marshal.AllocHGlobal(bytes.Length);
            Marshal.Copy(bytes, 0, blob, bytes.Length);
            var cred = new Credential
            {
                Flags = 0,
                Type = CredTypeGeneric,
                TargetName = target,
                CredentialBlobSize = bytes.Length,
                CredentialBlob = blob,
                Persist = CredPersistLocalMachine,
            };
            return CredWriteW(ref cred, 0);
        }
        catch
        {
            return false;
        }
        finally
        {
            Array.Clear(bytes, 0, bytes.Length);
            if (blob != IntPtr.Zero)
            {
                for (int i = 0; i < bytes.Length; i++)
                {
                    Marshal.WriteByte(blob, i, 0);
                }

                Marshal.FreeHGlobal(blob);
            }
        }
    }

    private static string? ReadSecret(string target)
    {
        IntPtr ptr = IntPtr.Zero;
        try
        {
            if (!CredReadW(target, CredTypeGeneric, 0, out ptr) || ptr == IntPtr.Zero)
            {
                return null;
            }

            var cred = Marshal.PtrToStructure<Credential>(ptr);
            if (cred.CredentialBlob == IntPtr.Zero || cred.CredentialBlobSize <= 0)
            {
                return null;
            }

            byte[] bytes = new byte[cred.CredentialBlobSize];
            try
            {
                Marshal.Copy(cred.CredentialBlob, bytes, 0, bytes.Length);
                return Encoding.Unicode.GetString(bytes);
            }
            finally
            {
                Array.Clear(bytes, 0, bytes.Length);
            }
        }
        catch
        {
            return null;
        }
        finally
        {
            if (ptr != IntPtr.Zero)
            {
                try
                {
                    CredFree(ptr);
                }
                catch
                {
                }
            }
        }
    }

    private static void DeleteSecret(string target)
    {
        try
        {
            CredDeleteW(target, CredTypeGeneric, 0);
        }
        catch
        {
        }
    }
}
