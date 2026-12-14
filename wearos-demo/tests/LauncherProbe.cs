using System;
using System.Collections.Generic;
using System.Linq;
using System.Net;
using System.Net.Sockets;
using System.Reflection;
using System.IO;
using System.Security.Cryptography;
using System.Web.Script.Serialization;
using Microsoft.Win32;

internal static class LauncherProbe
{
    private static int Main(string[] args)
    {
        try
        {
            Type launcher = Assembly.LoadFrom(args[0]).GetType("StandaloneLauncher", true);
            BindingFlags flags = BindingFlags.Static | BindingFlags.NonPublic;
            switch (args[1])
            {
                case "acceleration-result":
                    Console.WriteLine(launcher.GetMethod("AccelerationAvailable", flags).Invoke(null,
                        new object[] { Int32.Parse(args[2]), File.ReadAllText(args[3]) }));
                    break;
                case "acceleration-flow":
                    int checks = 0, firmwareReads = 0, featureReads = 0, enables = 0;
                    Func<bool> check = delegate { return Boolean.Parse(args[checks++ == 0 ? 2 : 3]); };
                    Func<bool?> firmware = delegate
                    {
                        firmwareReads++;
                        return args[4] == "unknown" ? (bool?)null : Boolean.Parse(args[4]);
                    };
                    Func<int?> feature = delegate
                    {
                        featureReads++;
                        return args[5] == "unknown" ? (int?)null : Int32.Parse(args[5]);
                    };
                    Func<int> enable = delegate
                    {
                        enables++;
                        if (args[6] == "cancel") throw new System.ComponentModel.Win32Exception(1223);
                        return Int32.Parse(args[6]);
                    };
                    try
                    {
                        launcher.GetMethod("EnsureEmulatorAccelerationWith", flags).Invoke(null,
                            new object[] { check, firmware, feature, enable });
                    }
                    finally
                    {
                        Console.WriteLine("checks=" + checks + ";firmware=" + firmwareReads +
                            ";feature=" + featureReads + ";enables=" + enables);
                    }
                    break;
                case "acceleration-check":
                    object acceleration = launcher.GetMethod("RunAccelerationCheck", flags).Invoke(null,
                        new object[] { args[2], new[] { args[3] }, args[3] == "acceleration-timeout" ? 100 : 10000 });
                    Console.WriteLine("usable=" + launcher.GetMethod("AccelerationAvailable", flags).Invoke(null,
                        new[] { acceleration.GetType().GetField("ExitCode").GetValue(acceleration),
                            acceleration.GetType().GetField("Output").GetValue(acceleration) }));
                    break;
                case "platform-setup-info":
                    var setupInfo = (System.Diagnostics.ProcessStartInfo)launcher.GetMethod("HypervisorPlatformSetupInfo", flags)
                        .Invoke(null, null);
                    Console.WriteLine(new JavaScriptSerializer().Serialize(new {
                        setupInfo.FileName, setupInfo.Arguments, setupInfo.WorkingDirectory,
                        setupInfo.UseShellExecute, setupInfo.Verb
                    }));
                    break;
                case "confirm-sdk":
                    launcher.GetMethod("ConfirmSdkTerms", flags).Invoke(null, null);
                    Console.WriteLine("approved");
                    break;
                case "confirm-adb":
                    launcher.GetMethod("ConfirmAdbKeyCreation", flags).Invoke(null, new object[] { "test-adbkey" });
                    Console.WriteLine("approved");
                    break;
                case "sdk-setup":
                    launcher.GetField("Sdk", flags).SetValue(null, args[2]);
                    launcher.GetField("JavaHome", flags).SetValue(null, args[3]);
                    launcher.GetMethod("EnsureSdkSetup", flags).Invoke(null, new object[] { args[4] });
                    break;
                case "select":
                    object json = new JavaScriptSerializer().DeserializeObject(System.IO.File.ReadAllText(args[2]));
                    object selected = launcher.GetMethod("SelectDevAsset", flags).Invoke(null, new[] { json });
                    Console.WriteLine(selected.GetType().GetField("Name").GetValue(selected));
                    break;
                case "extract":
                    launcher.GetMethod("ExtractZip", flags).Invoke(null, new object[] { args[2], args[3] });
                    break;
                case "hash":
                    launcher.GetMethod("VerifyHash", flags).Invoke(null,
                        new object[] { args[2], args[3], System.Security.Cryptography.SHA256.Create() });
                    break;
                case "publish-key":
                    launcher.GetMethod("PublishAdbKeyPair", flags).Invoke(null, new object[] { args[2], args[3] });
                    break;
                case "inspect-apk":
                    launcher.GetField("Sdk", BindingFlags.Static | BindingFlags.NonPublic).SetValue(null, args[2]);
                    Console.WriteLine(launcher.GetMethod("VerifyDevApk", flags).Invoke(null, new object[] { args[3] }));
                    break;
                case "offline":
                    WebRequest.DefaultWebProxy = null;
                    using (MemoryStream stream = new MemoryStream())
                        launcher.GetMethod("DownloadTo", flags).Invoke(null, new object[] { args[2], stream, 1024L });
                    break;
                case "cache":
                    launcher.GetField("Sdk", BindingFlags.Static | BindingFlags.NonPublic).SetValue(null, args[2]);
                    string cached = (string)launcher.GetMethod("UseCachedApkFrom", flags).Invoke(null,
                        new object[] { args[3], null, args[4] });
                    Console.WriteLine(cached);
                    break;
                case "transient":
                    WebExceptionStatus status = (WebExceptionStatus)Enum.Parse(typeof(WebExceptionStatus), args[2]);
                    bool transient = (bool)launcher.GetMethod("IsTransientNetworkFailure", flags).Invoke(null,
                        new object[] { new WebException("fixture", status) });
                    Console.WriteLine(transient);
                    break;
                case "sign-test":
                    using (RSACryptoServiceProvider rsa = new RSACryptoServiceProvider(2048))
                    {
                        string canonical = (string)launcher.GetMethod("CanonicalUpdateMessage", flags)
                            .Invoke(null, new object[] { args[2], args[3], args[4] });
                        string signature = Convert.ToBase64String(rsa.SignData(
                            System.Text.Encoding.UTF8.GetBytes(canonical), CryptoConfig.MapNameToOID("SHA256")));
                        Console.WriteLine(new JavaScriptSerializer().Serialize(new {
                            publicKey = rsa.ToXmlString(false), signature = signature
                        }));
                    }
                    break;
                case "verify-pinned-signature":
                    Console.WriteLine((bool)launcher.GetMethod("VerifyUpdateSignature", flags).Invoke(null,
                        new object[] { launcher.GetMethod("ReadUpdatePublicKey", flags).Invoke(null, null), args[2], args[3], args[4], args[5] }));
                    break;
                case "read-launcher-manifest":
                    ServicePointManager.SecurityProtocol = SecurityProtocolType.Tls12;
                    object publicManifest = launcher.GetMethod("ReadLauncherManifest", flags).Invoke(null, null);
                    Console.WriteLine(new JavaScriptSerializer().Serialize(publicManifest));
                    break;
                case "select-update":
                    object releaseAssets = new JavaScriptSerializer().DeserializeObject(File.ReadAllText(args[2]));
                    object[] assets = (object[])releaseAssets;
                    Dictionary<string, object> manifest = (Dictionary<string, object>)
                        new JavaScriptSerializer().DeserializeObject(File.ReadAllText(args[3]));
                    object update = launcher.GetMethod("SelectLauncherUpdate", flags).Invoke(null,
                        new object[] { assets, args[4], manifest, args[5], args[6] });
                    Console.WriteLine(update == null ? "none" : update.GetType().GetField("FileName").GetValue(update));
                    break;
                case "batch":
                    object result = launcher.GetMethod("RunBatch", flags).Invoke(null,
                        new object[] { args[2], new[] { args[3] }, null, true, false });
                    Console.Write(((string)result.GetType().GetField("Output").GetValue(result)));
                    return (int)result.GetType().GetField("ExitCode").GetValue(result);
                case "ports":
                    CheckPort(launcher, IPAddress.Loopback);
                    if (Socket.OSSupportsIPv6) CheckPort(launcher, IPAddress.IPv6Loopback);
                    break;
                case "emulator-arguments":
                    string[] emulatorArgs = (string[])launcher.GetMethod("BuildEmulatorArguments", flags)
                        .Invoke(null, new object[] { Int32.Parse(args[2]), args[3] == "true", args.Length < 5 ? "127.0.0.2" : args[4] == "none" ? null : args[4] });
                    Console.WriteLine(String.Join(" ", emulatorArgs));
                    break;
                case "demo-transports":
                    var transports = (System.Text.RegularExpressions.MatchCollection)launcher.GetMethod("DemoTransports", flags)
                        .Invoke(null, new object[] { File.ReadAllText(args[2]), Int32.Parse(args[3]) });
                    foreach (System.Text.RegularExpressions.Match transport in transports)
                        Console.WriteLine(transport.Groups[1].Value);
                    break;
                case "dns-fixture":
                    Type resolver = launcher.Assembly.GetType("SimulatorDnsResolver", true);
                    using (IDisposable dns = (IDisposable)Activator.CreateInstance(resolver,
                        BindingFlags.Instance | BindingFlags.NonPublic, null,
                        new object[] { "device-lab.local", Int32.Parse(args[2]), args.Length > 3
                            ? new[] { IPAddress.Parse(args[3]) } : new IPAddress[0] }, null))
                    {
                        Console.WriteLine("ready");
                        Console.Out.Flush();
                        Console.ReadLine();
                    }
                    break;
                case "dns-fallback-fixture":
                    Type fallbackResolver = launcher.Assembly.GetType("SimulatorDnsResolver", true);
                    using (IDisposable dns = (IDisposable)Activator.CreateInstance(fallbackResolver,
                        BindingFlags.Instance | BindingFlags.NonPublic, null,
                        new object[] { "device-lab.local", Int32.Parse(args[2]), new IPAddress[0] }, null))
                    {
                        Console.WriteLine(fallbackResolver.GetField("ListenAddress", BindingFlags.Instance | BindingFlags.NonPublic).GetValue(dns));
                        Console.Out.Flush();
                        Console.ReadLine();
                    }
                    break;
                case "dns-changing-fixture":
                    Type dynamicResolver = launcher.Assembly.GetType("SimulatorDnsResolver", true);
                    object gate = new object();
                    IPAddress currentUpstream = IPAddress.Parse(args[3]);
                    Func<IPAddress[]> provider = delegate {
                        lock (gate) return new[] { currentUpstream };
                    };
                    using (IDisposable dns = (IDisposable)Activator.CreateInstance(dynamicResolver,
                        BindingFlags.Instance | BindingFlags.NonPublic, null,
                        new object[] { "device-lab.local", Int32.Parse(args[2]), provider }, null))
                    {
                        Console.WriteLine("ready");
                        Console.Out.Flush();
                        string next;
                        while (!String.IsNullOrEmpty(next = Console.ReadLine()))
                        {
                            lock (gate) currentUpstream = IPAddress.Parse(next);
                            Console.WriteLine("ready");
                            Console.Out.Flush();
                        }
                    }
                    break;
                case "dns-upstream-count":
                    Type dnsType = launcher.Assembly.GetType("SimulatorDnsResolver", true);
                    var servers = (IPAddress[])dnsType.GetMethod("SystemDnsServers", flags).Invoke(null, null);
                    Console.WriteLine(servers.Length);
                    break;
                case "dns-alias":
                    byte[] protectedAlias = ProtectDnsAlias(args[2]);
                    Console.WriteLine(launcher.GetMethod("ReadLocalDnsAliasValue", flags).Invoke(null, new object[] { protectedAlias }));
                    break;
                case "dns-invalid-protected":
                    launcher.GetMethod("ReadLocalDnsAliasValue", flags).Invoke(null, new object[] { new byte[] { 1, 2, 3 } });
                    break;
                case "dns-disabled":
                    Console.WriteLine(launcher.GetMethod("ReadLocalDnsAliasValue", flags).Invoke(null, new object[] { null }) ?? "(disabled)");
                    break;
                case "dns-registry-fixture":
                    string testKeyPath = @"Software\WEARTAK-SIM-DEV-Test-" + Guid.NewGuid().ToString("N");
                    try
                    {
                        using (RegistryKey key = Registry.CurrentUser.CreateSubKey(testKeyPath))
                        {
                            MethodInfo read = launcher.GetMethod("ReadLocalDnsAliasKey", flags);
                            if (read.Invoke(null, new object[] { key }) != null) throw new Exception("Unexpected default DNS alias.");
                            byte[] data = ProtectDnsAlias("device-lab.local");
                            key.SetValue("LocalDnsAlias", data, RegistryValueKind.Binary);
                            if (!Object.Equals(read.Invoke(null, new object[] { key }), "device-lab.local"))
                                throw new Exception("Protected DNS alias mismatch.");
                            key.SetValue("LocalDnsAlias", "invalid", RegistryValueKind.String);
                            try { read.Invoke(null, new object[] { key }); throw new Exception("Invalid DNS value accepted."); }
                            catch (TargetInvocationException) { }
                            Console.WriteLine("ok");
                        }
                    }
                    finally { Registry.CurrentUser.DeleteSubKey(testKeyPath, false); }
                    break;
                case "ensure-avd":
                    launcher.GetField("Sdk", flags).SetValue(null, args[2]);
                    launcher.GetField("AvdHome", flags).SetValue(null, args[3]);
                    launcher.GetMethod("EnsureAvd", flags).Invoke(null, null);
                    break;
                case "wait-missing-parent":
                    launcher.GetMethod("WaitForUpdateParent", flags).Invoke(null, new object[] { -1 });
                    Console.WriteLine("returned");
                    break;
                case "update-paths":
                    Console.WriteLine((bool)launcher.GetMethod("IsValidUpdateWorkerPaths", flags)
                        .Invoke(null, new object[] { args[2], args[3] }));
                    break;
                case "update-target-name":
                    Console.WriteLine((bool)launcher.GetMethod("IsValidLauncherTargetName", flags)
                        .Invoke(null, new object[] { args[2] }));
                    break;
                case "cleanup-test":
                    string root = (string)launcher.GetField("Root", flags).GetValue(null);
                    string build = DateTime.UtcNow.ToString("yyyyMMdd'T'HHmmssfff'Z'", System.Globalization.CultureInfo.InvariantCulture)
                        + "-" + Guid.NewGuid().ToString("N").Substring(0, 8);
                    string helper = Path.Combine(root, "update-worker-" + Guid.NewGuid().ToString("N") + ".exe");
                    string backup = Path.Combine(root, "rollback-" + build + ".exe");
                    string cleanupManifest = Path.Combine(root, "verified-update-" + Guid.NewGuid().ToString("N") + ".json");
                    string stage = Path.Combine(args[2], ".WEARTAK-SIM-DEV-" + build + "-windows-x86_64.exe."
                        + Guid.NewGuid().ToString("N") + ".staged");
                    Directory.CreateDirectory(root);
                    File.WriteAllText(helper, "helper");
                    File.WriteAllText(backup, "backup");
                    File.WriteAllText(cleanupManifest, "manifest");
                    File.WriteAllText(stage, "stage");
                    string cleanupTarget = Path.Combine(args[2], "WEARTAK-SIM-DEV-" + build + "-windows-x86_64.exe");
                    try
                    {
                        launcher.GetMethod("CleanupUpdateWorker", flags).Invoke(null,
                            new object[] { helper, cleanupTarget, backup, cleanupManifest, stage });
                        if (File.Exists(helper) || File.Exists(backup) || File.Exists(cleanupManifest) || File.Exists(stage))
                            throw new InvalidOperationException("Update cleanup left temporary artifacts.");
                    }
                    finally
                    {
                        foreach (string path in new[] { helper, backup, cleanupManifest, stage })
                            if (File.Exists(path)) File.Delete(path);
                    }
                    Console.WriteLine("clean");
                    break;
                case "adb-version":
                    launcher.GetMethod("VerifyAdbIsolationSupport", flags).Invoke(null, new object[] { args[2] });
                    break;
                case "child":
                    object child = launcher.GetMethod("RunProcess", flags).Invoke(null,
                        new object[] { args[2], new string[0], true, null, false });
                    Console.Write(child.GetType().GetField("Output").GetValue(child));
                    return (int)child.GetType().GetField("ExitCode").GetValue(child);
                case "emulator-output":
                    using (var emulator = (System.Diagnostics.Process)launcher.GetMethod("StartEmulatorProcess", flags)
                        .Invoke(null, new object[] { args[2], new[] { args[3] }, null }))
                    {
                        emulator.WaitForExit();
                        if (args[3] == "emulator-failure")
                            launcher.GetMethod("RequireEmulatorRunning", flags).Invoke(null, new object[] { emulator });
                        return emulator.ExitCode;
                    }
                case "interactive":
                    object interactive = launcher.GetMethod("RunBatch", flags).Invoke(null,
                        new object[] { args[2], new[] { args[3], args.Length > 4 ? args[4] : "interactive" }, null, false, false });
                    return (int)interactive.GetType().GetField("ExitCode").GetValue(interactive);
                default:
                    throw new InvalidOperationException("Unknown test operation.");
            }
            return 0;
        }
        catch (Exception error)
        {
            Console.Error.WriteLine((error.InnerException ?? error).Message);
            return 1;
        }
    }

    private static byte[] ProtectDnsAlias(string alias)
    {
        byte[] machine = ProtectedData.Protect(System.Text.Encoding.UTF8.GetBytes(alias),
            System.Text.Encoding.UTF8.GetBytes("WEARTAK-SIM-DEV-MACHINE-DNS-v1"),
            DataProtectionScope.LocalMachine);
        try
        {
            return ProtectedData.Protect(machine,
                System.Text.Encoding.UTF8.GetBytes("WEARTAK-SIM-DEV-LOCAL-DNS-v1"),
                DataProtectionScope.CurrentUser);
        }
        finally { Array.Clear(machine, 0, machine.Length); }
    }

    private static void CheckPort(Type launcher, IPAddress address)
    {
        TcpListener listener = new TcpListener(address, 0);
        listener.Start();
        try
        {
            int port = ((IPEndPoint)listener.LocalEndpoint).Port;
            MethodInfo owners = launcher.GetMethod("PortOwners",
                BindingFlags.Static | BindingFlags.NonPublic, null, new[] { typeof(int) }, null);
            int[] pids = (int[])owners.Invoke(null, new object[] { port });
            if (!pids.Contains(System.Diagnostics.Process.GetCurrentProcess().Id))
                throw new InvalidOperationException("Listener owner was not found for " + address);
            MethodInfo available = launcher.GetMethod("PortAvailable", BindingFlags.Static | BindingFlags.NonPublic);
            if ((bool)available.Invoke(null, new object[] { port }))
                throw new InvalidOperationException("Occupied listener was reported available for " + address);
            Console.WriteLine("Verified " + address);
        }
        finally { listener.Stop(); }
    }
}
