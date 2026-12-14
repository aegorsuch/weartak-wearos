using System;
using System.Collections.Generic;
using System.ComponentModel;
using System.Diagnostics;
using System.Globalization;
using System.IO;
using System.IO.Compression;
using System.Linq;
using System.Management;
using Microsoft.Win32;
using System.Net;
using System.Net.Sockets;
using System.Runtime.InteropServices;
using System.Security.Cryptography;
using System.Text;
using System.Text.RegularExpressions;
using System.Threading;
using System.Web.Script.Serialization;

internal static class StandaloneLauncher
{
    private const string PackageName = "com.weartak.wearos.dev";
    private const string SignerSha256 = "a3ed63aa088d53fcd0b5e3f2dabeda4cf06775bbaa0b5d29e4d4a286a16d4830";
    private const string AvdName = "WearTAK_Demo";
    private const string ImageId = "system-images;android-35-ext15;android-wear;x86_64";
    private const string ReleaseApi = "https://api.github.com/repos/aegorsuch/weartak-wearos/releases/tags/WearTAK-Dev";
    private const string UpdateManifestUrl = "https://raw.githubusercontent.com/aegorsuch/weartak-wearos/weartak-sim-dev-update/wearos-demo/update-manifest.json";
    private const string JavaApi = "https://api.adoptium.net/v3/assets/latest/17/hotspot?architecture=x64&image_type=jre&os=windows&vendor=eclipse";
    private const string ToolsUrl = "https://dl.google.com/android/repository/commandlinetools-win-13114758_latest.zip";
    private const string ToolsSha1 = "54a582f3bf73e04253602f2d1c80bd5868aac115";
    private static readonly string Root = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "WEARTAK-SIM-DEV");
    private static readonly string Sdk = Path.Combine(Root, "sdk");
    private static readonly string JavaHome = Path.Combine(Root, "java");
    private static readonly string AndroidHome = Path.Combine(Root, "android");
    private static readonly string AvdHome = Path.Combine(AndroidHome, "avd");
    private static readonly string CacheHome = Path.Combine(Root, "cache");
    private static readonly string CachedApk = Path.Combine(CacheHome, "WearTAK-Dev-x86_64.apk");
    private static readonly JavaScriptSerializer Json = new JavaScriptSerializer { MaxJsonLength = 2 * 1024 * 1024 };

    private static int Main(string[] args)
    {
        try
        {
            if (args.Length > 0 && args[0] == "--apply-update") return ApplyLauncherUpdate(args);
            if (args.Length > 0 && args[0] == "--cleanup-update-worker")
            {
                if (args.Length < 6) throw new InvalidOperationException("Invalid update cleanup arguments.");
                CleanupUpdateWorker(args[1], args[2], args[3], args[4], args[5]);
                args = args.Skip(6).ToArray();
            }
            if (args.Length == 1 && args[0] == "--resume-after-update-failure")
            {
                string failure = Path.Combine(Root, "update-failure.txt");
                if (File.Exists(failure))
                {
                    Console.Error.WriteLine("WEARTAK-SIM-DEV update failed: " + File.ReadAllText(failure));
                    File.Delete(failure);
                }
            }
            else if (args.Length != 0) throw new InvalidOperationException("This launcher does not accept arguments.");
            ServicePointManager.SecurityProtocol = SecurityProtocolType.Tls12;
            using (Mutex gate = new Mutex(false, @"Local\WEARTAK-SIM-DEV-Launcher"))
            {
                bool locked;
                try { locked = gate.WaitOne(0); }
                catch (AbandonedMutexException) { locked = true; }
                if (!locked) throw new InvalidOperationException("Another WEARTAK-SIM-DEV launcher is running.");
                try { Run(); }
                finally { gate.ReleaseMutex(); }
            }
            return 0;
        }
        catch (Exception error)
        {
            Console.Error.WriteLine("WEARTAK-SIM-DEV: " + error.Message);
            if (!Console.IsInputRedirected && !(args.Length > 0 && args[0] == "--apply-update"))
            {
                Console.Error.WriteLine("Press Enter to close.");
                Console.ReadLine();
            }
            return 1;
        }
    }

    private static void Run()
    {
        if (!Environment.Is64BitOperatingSystem ||
            String.Equals(Environment.GetEnvironmentVariable("PROCESSOR_ARCHITECTURE"), "ARM64", StringComparison.OrdinalIgnoreCase) ||
            String.Equals(Environment.GetEnvironmentVariable("PROCESSOR_ARCHITEW6432"), "ARM64", StringComparison.OrdinalIgnoreCase))
            throw new InvalidOperationException("64-bit Windows on an Intel or AMD processor is required.");
        Directory.CreateDirectory(Root);
        Directory.CreateDirectory(Sdk);
        Directory.CreateDirectory(AvdHome);
        string sdkManager = Path.Combine(Sdk, @"cmdline-tools\latest\bin\sdkmanager.bat");
        EnsureSdkSetup(sdkManager);
        EnsureAdbKey();

        if (CheckAndLaunchLauncherUpdate()) return;
        EnsureEmulatorAcceleration();
        string activity;
        string apk = ResolveDevApk(out activity);
        EnsureAvd();
        SimulatorDnsResolver dns = null;
        string alias = ReadLocalDnsAlias();
        if (alias != null)
        {
            try { dns = new SimulatorDnsResolver(alias); }
            catch (SocketException error) { Console.Error.WriteLine("Simulator DNS alias unavailable: " + error.Message); }
            catch (InvalidOperationException error) { Console.Error.WriteLine("Simulator DNS alias unavailable: " + error.Message); }
        }
        try { LaunchAvd(apk, activity, dns == null ? null : dns.ListenAddress); }
        finally { if (dns != null) dns.Dispose(); }
    }

    private static bool? ReadYesNo(string prompt)
    {
        while (true)
        {
            Console.Write(prompt + " [y/n]: ");
            string answer = Console.ReadLine();
            if (answer == null) return null;
            answer = answer.Trim();
            if (String.Equals(answer, "y", StringComparison.OrdinalIgnoreCase) ||
                String.Equals(answer, "yes", StringComparison.OrdinalIgnoreCase)) return true;
            if (String.Equals(answer, "n", StringComparison.OrdinalIgnoreCase) ||
                String.Equals(answer, "no", StringComparison.OrdinalIgnoreCase)) return false;
            Console.WriteLine("Please enter y or n.");
        }
    }

    private static void ConfirmSdkTerms()
    {
        Console.WriteLine("Google Android SDK terms: https://developer.android.com/studio/terms");
        if (ReadYesNo("Accept all Android SDK tool and package licenses automatically and download the required tools?") != true)
            throw new InvalidOperationException("Android SDK terms were not accepted; no SDK tools downloaded or licenses accepted.");
    }

    private static void EnsureSdkSetup(string sdkManager)
    {
        bool needTools = !File.Exists(sdkManager);
        bool needPackages = !SdkPackagesInstalled();
        if (needTools || needPackages) ConfirmSdkTerms();
        EnsureJava();
        if (needTools) InstallSdkTools();
        if (needPackages) EnsureSdkPackages(sdkManager);
    }

    private const string AccelerationHelp = "https://developer.android.com/studio/run/emulator-acceleration#vm-windows-whpx";

    private static void EnsureEmulatorAcceleration()
    {
        EnsureEmulatorAccelerationWith(
            delegate
            {
                CommandResult result = RunAccelerationCheck(Path.Combine(Sdk, @"emulator\emulator.exe"),
                    new[] { "-accel-check" }, 60000);
                return AccelerationAvailable(result.ExitCode, result.Output);
            },
            ReadFirmwareVirtualization, ReadHypervisorPlatformState, EnableHypervisorPlatform);
    }

    private static void EnsureEmulatorAccelerationWith(Func<bool> check, Func<bool?> firmware,
        Func<int?> platformState, Func<int> enable)
    {
        Console.WriteLine("Checking emulator CPU acceleration.");
        if (check()) return;
        if (firmware() == false)
            throw new InvalidOperationException("CPU virtualization is disabled in BIOS/UEFI. Enable Intel VT-x or AMD SVM " +
                "using the PC manufacturer's instructions; the launcher cannot change firmware settings. " + AccelerationHelp);

        int? state = platformState();
        Console.WriteLine("Windows Hypervisor Platform state: " +
            (state == 1 ? "enabled" : state == 2 ? "disabled" : state == 3 ? "not installed" : "unknown") + ".");
        if (state == 1)
            throw new InvalidOperationException("Windows Hypervisor Platform is already enabled, but emulator acceleration is unavailable. " +
                "A pending Windows restart or firmware/administrator configuration may be blocking it. " +
                "No restart or configuration change was requested. Ask your administrator if this PC cannot be restarted. " + AccelerationHelp);

        Console.WriteLine("WearTAK needs usable hardware acceleration; there is no supported no-acceleration fallback.");
        Console.WriteLine("Setup can enable Windows Hypervisor Platform with administrator approval. " +
            "Windows may still require a restart before it works. The launcher will never request or force a restart, " +
            "change BIOS/boot settings, or disable Windows security features.");
        Console.WriteLine("Setup help: " + AccelerationHelp);
        if (ReadYesNo("Enable Windows Hypervisor Platform now (administrator approval required)?") != true)
            throw new InvalidOperationException("Windows Hypervisor Platform setup was not approved. No Windows feature was changed; emulator not started.");

        int code;
        try { code = enable(); }
        catch (Win32Exception error)
        {
            if (error.NativeErrorCode != 1223) throw;
            throw new InvalidOperationException("Windows administrator approval was cancelled. Setup was not started; emulator not started.", error);
        }
        Console.WriteLine("Windows Hypervisor Platform setup exit code: " + code.ToString(CultureInfo.InvariantCulture) +
            " (0x" + unchecked((uint)code).ToString("X8", CultureInfo.InvariantCulture) + ").");
        if (code != 0 && code != 3010)
            throw new InvalidOperationException("Windows feature setup failed. Copy this console text to your administrator. " +
                "Windows servicing details: " + Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.Windows), @"Logs\DISM\dism.log") +
                ". No restart was requested by the launcher. " + AccelerationHelp);

        Console.WriteLine(code == 3010
            ? "Windows reports a restart is required to finish enabling the platform. No restart was requested."
            : "Windows feature setup completed. Rechecking actual emulator acceleration.");
        if (check())
        {
            Console.WriteLine("Emulator acceleration is usable; continuing without restarting Windows.");
            return;
        }
        throw new InvalidOperationException(code == 3010
            ? "Windows requires a restart before this emulator can run. Setup is saved; nothing will restart automatically. " +
              "Run WearTAK again after a normal, user-scheduled restart. If restarts are prohibited, this PC cannot run the emulator yet."
            : "Setup completed, but emulator acceleration is still unavailable. Windows may require a restart or administrator assistance. " +
              "Nothing will restart automatically. " + AccelerationHelp);
    }

    private static bool AccelerationAvailable(int exitCode, string output)
    {
        Match status = Regex.Match(output ?? "", @"(?m)^accel:[ \t]*\r?\n(?<code>\d+)[ \t]*\r?$");
        if (!status.Success)
            throw new InvalidOperationException("Emulator acceleration check returned an unrecognized result (exit code " +
                exitCode.ToString(CultureInfo.InvariantCulture) + "). Copy the [emulator acceleration] lines above. " +
                "No Windows feature change was requested.");
        return exitCode == 0 && status.Groups["code"].Value == "0";
    }

    private static CommandResult RunAccelerationCheck(string path, string[] args, int timeoutMilliseconds)
    {
        using (Process process = StartProcess(path, args, true, null, false, false, true))
        {
            StringBuilder output = new StringBuilder();
            process.OutputDataReceived += (sender, eventArgs) =>
            {
                if (eventArgs.Data == null) return;
                output.AppendLine(eventArgs.Data);
                WriteEmulatorOutput("acceleration", eventArgs.Data);
            };
            process.ErrorDataReceived += (sender, eventArgs) =>
            {
                if (eventArgs.Data != null) WriteEmulatorOutput("acceleration stderr", eventArgs.Data);
            };
            process.BeginOutputReadLine();
            process.BeginErrorReadLine();
            if (!process.WaitForExit(timeoutMilliseconds))
            {
                try { process.Kill(); }
                catch (InvalidOperationException) { if (!process.HasExited) throw; }
                process.WaitForExit();
                throw new InvalidOperationException("Emulator acceleration check timed out. No Windows feature change was requested.");
            }
            process.WaitForExit();
            return new CommandResult { ExitCode = process.ExitCode, Output = output.ToString() };
        }
    }

    private static object ReadWmiValue(string query, string property)
    {
        try
        {
            using (ManagementObjectSearcher search = new ManagementObjectSearcher(query))
            {
                search.Options.Timeout = TimeSpan.FromSeconds(15);
                using (ManagementObjectCollection results = search.Get())
                    foreach (ManagementObject row in results)
                        using (row) return row[property];
            }
        }
        catch (ManagementException error) { Console.WriteLine("Windows capability query unavailable: " + error.Message); }
        catch (UnauthorizedAccessException error) { Console.WriteLine("Windows capability query denied: " + error.Message); }
        catch (COMException error) { Console.WriteLine("Windows capability query unavailable: " + error.Message); }
        return null;
    }

    private static bool? ReadFirmwareVirtualization()
    {
        // An active hypervisor can hide processor capabilities from WMI.
        if (Object.Equals(ReadWmiValue("SELECT HypervisorPresent FROM Win32_ComputerSystem", "HypervisorPresent"), true))
            return true;
        return ReadWmiValue("SELECT VirtualizationFirmwareEnabled FROM Win32_Processor", "VirtualizationFirmwareEnabled") as bool?;
    }

    private static int? ReadHypervisorPlatformState()
    {
        object value = ReadWmiValue("SELECT InstallState FROM Win32_OptionalFeature WHERE Name='HypervisorPlatform'", "InstallState");
        return value == null ? (int?)null : Convert.ToInt32(value, CultureInfo.InvariantCulture);
    }

    private static ProcessStartInfo HypervisorPlatformSetupInfo()
    {
        return new ProcessStartInfo
        {
            FileName = Path.Combine(Environment.SystemDirectory, "dism.exe"),
            WorkingDirectory = Environment.SystemDirectory,
            Arguments = "/Online /Enable-Feature /FeatureName:HypervisorPlatform /All /NoRestart /English",
            UseShellExecute = true,
            Verb = "runas"
        };
    }

    private static int EnableHypervisorPlatform()
    {
        Console.WriteLine("Requesting Windows administrator approval for HypervisorPlatform only, with /NoRestart.");
        using (Process setup = Process.Start(HypervisorPlatformSetupInfo()))
        {
            if (setup == null) throw new InvalidOperationException("Windows feature setup could not be started.");
            setup.WaitForExit();
            return setup.ExitCode;
        }
    }

    private static string ReadLocalDnsAlias()
    {
        using (RegistryKey key = Registry.CurrentUser.OpenSubKey(@"Software\WearTAK\WEARTAK-SIM-DEV"))
        {
            return ReadLocalDnsAliasKey(key);
        }
    }

    private static string ReadLocalDnsAliasKey(RegistryKey key)
    {
        return key == null ? null : ReadLocalDnsAliasValue(key.GetValue("LocalDnsAlias"));
    }

    private static string ReadLocalDnsAliasValue(object value)
    {
        if (value == null) return null;
        byte[] protectedAlias = value as byte[];
        if (protectedAlias == null || protectedAlias.Length > 4096)
            throw new InvalidOperationException("Invalid simulator local DNS configuration.");
        return DecodeLocalDnsAlias(protectedAlias);
    }

    private static string DecodeLocalDnsAlias(byte[] protectedAlias)
    {
        byte[] machineProtected = ProtectedData.Unprotect(protectedAlias,
            Encoding.UTF8.GetBytes("WEARTAK-SIM-DEV-LOCAL-DNS-v1"), DataProtectionScope.CurrentUser);
        byte[] clear;
        try
        {
            clear = ProtectedData.Unprotect(machineProtected,
                Encoding.UTF8.GetBytes("WEARTAK-SIM-DEV-MACHINE-DNS-v1"), DataProtectionScope.LocalMachine);
        }
        finally { Array.Clear(machineProtected, 0, machineProtected.Length); }
        string alias;
        try { alias = new UTF8Encoding(false, true).GetString(clear); }
        finally { Array.Clear(clear, 0, clear.Length); }
        if (alias.Length > 253 || !Regex.IsMatch(alias,
            @"\A[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?(?:\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)*\.local\z",
            RegexOptions.IgnoreCase | RegexOptions.CultureInvariant))
            throw new InvalidOperationException("Invalid simulator local DNS alias configuration.");
        return alias;
    }

    private static bool SdkPackagesInstalled()
    {
        string image = Path.Combine(Sdk, @"system-images\android-35-ext15\android-wear\x86_64\system.img");
        string[] required = {
            Path.Combine(Sdk, @"platform-tools\adb.exe"),
            Path.Combine(Sdk, @"emulator\emulator.exe"),
            Path.Combine(Sdk, @"build-tools\35.0.0\aapt.exe"),
            Path.Combine(Sdk, @"build-tools\35.0.0\apksigner.bat"),
            image
        };
        return required.All(File.Exists);
    }

    private static void EnsureSdkPackages(string sdkManager)
    {
        Console.WriteLine("Accepting Android SDK licenses as approved.");
        RequireSuccess(RunBatch(sdkManager, new[] { "--sdk_root=" + Sdk, "--licenses" }, null, false, true), "SDK license review");
        RequireSuccess(RunBatch(sdkManager, new[] { "--sdk_root=" + Sdk, "platform-tools", "emulator", "build-tools;35.0.0", ImageId }, null), "SDK package installation");
    }

    private static void EnsureJava()
    {
        if (File.Exists(Path.Combine(JavaHome, @"bin\java.exe"))) return;
        if (Directory.Exists(JavaHome))
            throw new InvalidOperationException("Incomplete demo Java directory exists; inspect it before retrying: " + JavaHome);
        Console.WriteLine("Downloading Eclipse Temurin Java 17 runtime.");
        object[] assets = AsArray(ReadJson(JavaApi), "Java runtime list");
        if (assets.Length != 1) throw new InvalidOperationException("Expected exactly one official Java runtime.");
        Dictionary<string, object> binary = AsObject(AsObject(assets[0], "Java runtime")["binary"], "Java binary");
        Dictionary<string, object> package = AsObject(binary["package"], "Java package");
        string url = Text(package, "link");
        string digest = Text(package, "checksum");
        Uri uri = RequireHttps(url);
        if (!String.Equals(uri.Host, "github.com", StringComparison.OrdinalIgnoreCase) ||
            !uri.AbsolutePath.StartsWith("/adoptium/temurin17-binaries/releases/download/", StringComparison.Ordinal) ||
            !uri.AbsolutePath.EndsWith(".zip", StringComparison.OrdinalIgnoreCase) ||
            !Regex.IsMatch(digest, @"\A[0-9a-fA-F]{64}\z"))
            throw new InvalidOperationException("Unexpected official Java runtime metadata.");
        string temp = NewOwnedDirectory();
        try
        {
            string zip = Path.Combine(temp, "java.zip");
            Download(url, zip, 200L * 1024 * 1024);
            VerifyHash(zip, digest, SHA256.Create());
            string extracted = Path.Combine(temp, "extract");
            ExtractZip(zip, extracted);
            string[] children = Directory.GetDirectories(extracted);
            if (children.Length != 1 || !File.Exists(Path.Combine(children[0], @"bin\java.exe")))
                throw new InvalidOperationException("Java archive has an unexpected layout.");
            Directory.Move(children[0], JavaHome);
        }
        finally { Directory.Delete(temp, true); }
    }

    private static void InstallSdkTools()
    {
        Console.WriteLine("Downloading official Android command-line tools.");
        string temp = NewOwnedDirectory();
        try
        {
            string zip = Path.Combine(temp, "tools.zip");
            Download(ToolsUrl, zip, 200L * 1024 * 1024);
            VerifyHash(zip, ToolsSha1, SHA1.Create());
            string extracted = Path.Combine(temp, "extract");
            ExtractZip(zip, extracted);
            string tools = Path.Combine(extracted, "cmdline-tools");
            if (!File.Exists(Path.Combine(tools, @"bin\sdkmanager.bat")))
                throw new InvalidOperationException("Android command-line tools archive has an unexpected layout.");
            string parent = Path.Combine(Sdk, "cmdline-tools");
            Directory.CreateDirectory(parent);
            string target = Path.Combine(parent, "latest");
            if (Directory.Exists(target))
                throw new InvalidOperationException("Incomplete demo SDK tools directory exists; inspect it before retrying: " + target);
            Directory.Move(tools, target);
        }
        finally { Directory.Delete(temp, true); }
    }

    private static void EnsureAdbKey()
    {
        string key = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.UserProfile), @".android\adbkey");
        if (File.Exists(key)) return;
        if (File.Exists(key + ".pub"))
            throw new InvalidOperationException("An ADB public key already exists without its private key; inspect it before setup: " + key + ".pub");
        ConfirmAdbKeyCreation(key);
        string temporary = NewOwnedDirectory();
        try
        {
            string generated = Path.Combine(temporary, "adbkey");
            string adb = Path.Combine(Sdk, @"platform-tools\adb.exe");
            VerifyAdbIsolationSupport(adb);
            RequireSuccess(RunProcess(adb, new[] { "keygen", generated }, true, null), "ADB key generation");
            Directory.CreateDirectory(Path.GetDirectoryName(key));
            PublishAdbKeyPair(generated, key);
        }
        finally { Directory.Delete(temporary, true); }
    }

    private static void ConfirmAdbKeyCreation(string key)
    {
        Console.WriteLine("Windows ADB requires a profile authentication key at " + key + ".");
        if (ReadYesNo("Create a new key and public key there without replacing existing files?") != true)
            throw new InvalidOperationException("ADB key creation was not approved.");
    }

    private sealed class LauncherUpdate
    {
            public string BuildId;
            public string FileName;
            public string Url;
            public string Digest;
            public string Signature;
        }

        private static bool CheckAndLaunchLauncherUpdate()
        {
            object release;
            try { release = ReadJson(ReleaseApi); }
            catch (WebException error)
            {
                if (!IsTransientNetworkFailure(error)) throw;
                Console.WriteLine("Launcher update check offline; checking cached Dev APK.");
                return false;
            }

            Dictionary<string, object> releaseData = AsObject(release, "Dev release");
            if (Text(releaseData, "tag_name") != "WearTAK-Dev" || !Bool(releaseData, "prerelease") || Bool(releaseData, "draft"))
                throw new InvalidOperationException("Unexpected Dev release metadata.");
            object[] assets = AsArray(releaseData["assets"], "release assets");
            Dictionary<string, object> manifest;
            try
            {
                manifest = ReadLauncherManifest();
            }
            catch (WebException error)
            {
                if (!IsTransientNetworkFailure(error)) throw;
                Console.WriteLine("Launcher update manifest unavailable; checking cached Dev APK.");
                return false;
            }

            string buildId = Text(manifest, "build_id");
            LauncherUpdate update = SelectLauncherUpdate(assets, buildId, manifest, BuildInfo.Id, ReadUpdatePublicKey());
            if (update == null) return false;
            return StageAndLaunchUpdate(update);
        }

        private static Dictionary<string, object> ReadLauncherManifest()
        {
            using (MemoryStream data = new MemoryStream())
            {
                DownloadTo(UpdateManifestUrl, data, 128 * 1024);
                return AsObject(Json.DeserializeObject(Encoding.UTF8.GetString(data.ToArray())), "launcher update manifest");
            }
        }

        private static LauncherUpdate SelectLauncherUpdate(object[] assets, string buildId,
            Dictionary<string, object> manifest, string currentBuildId, string publicKeyXml)
        {
            string fileName = Text(manifest, "file");
            string manifestBuildId = Text(manifest, "build_id");
            string digest = Text(manifest, "sha256");
            string signature = Text(manifest, "signature");
            string expectedFile = "WEARTAK-SIM-DEV-" + buildId + "-windows-x86_64.exe";
            if (!Regex.IsMatch(buildId, @"\A\d{8}T\d{9}Z-[0-9a-f]{8}\z") ||
                manifestBuildId != buildId || fileName != expectedFile ||
                !Regex.IsMatch(digest, @"\A[0-9a-fA-F]{64}\z"))
                throw new InvalidOperationException("Signed launcher manifest fields do not match its release asset.");
            if (!VerifyUpdateSignature(publicKeyXml, buildId, fileName, digest, signature))
                throw new InvalidOperationException("Launcher update signature is invalid; refusing update.");

            List<Dictionary<string, object>> matching = assets.Select(value => AsObject(value, "release asset"))
                .Where(releaseAsset => Text(releaseAsset, "name") == fileName).ToList();
            if (matching.Count != 1) throw new InvalidOperationException("Signed launcher update does not identify exactly one EXE asset.");
            Dictionary<string, object> asset = matching[0];
            Uri uri = RequireHttps(Text(asset, "browser_download_url"));
            if (Text(asset, "state") != "uploaded" ||
                !String.Equals(uri.Host, "github.com", StringComparison.OrdinalIgnoreCase) ||
                Uri.UnescapeDataString(uri.AbsolutePath) != "/aegorsuch/weartak-wearos/releases/download/WearTAK-Dev/" + fileName ||
                !String.Equals(Text(asset, "digest"), "sha256:" + digest, StringComparison.OrdinalIgnoreCase))
                throw new InvalidOperationException("Launcher EXE asset metadata does not match signed manifest.");
            int comparison = String.CompareOrdinal(buildId, currentBuildId);
            if (comparison < 0) return null;
            if (comparison == 0)
            {
                string current = Process.GetCurrentProcess().MainModule.FileName;
                if (!String.Equals(HashFile(current), digest, StringComparison.OrdinalIgnoreCase))
                    throw new InvalidOperationException("Current launcher build ID has a different signed digest.");
                return null;
            }
            return new LauncherUpdate { BuildId = buildId, FileName = fileName, Url = Text(asset, "browser_download_url"), Digest = digest, Signature = signature };
        }

        private static string CanonicalUpdateMessage(string buildId, string fileName, string digest)
        {
            return "WEARTAK-SIM-DEV-UPDATE-v1\n" + buildId + "\n" + fileName + "\n" + digest.ToLowerInvariant() + "\n";
        }

        private static bool VerifyUpdateSignature(string publicKeyXml, string buildId, string fileName, string digest, string signature)
        {
            byte[] sig;
            try { sig = Convert.FromBase64String(signature); }
            catch (FormatException) { return false; }
            using (RSACryptoServiceProvider rsa = new RSACryptoServiceProvider())
            {
                rsa.FromXmlString(publicKeyXml);
                return rsa.VerifyData(Encoding.UTF8.GetBytes(CanonicalUpdateMessage(buildId, fileName, digest)),
                    CryptoConfig.MapNameToOID("SHA256"), sig);
            }
        }

        private static string ReadUpdatePublicKey()
        {
            using (Stream stream = typeof(StandaloneLauncher).Assembly.GetManifestResourceStream("WEARTAK_SIM_DEV.UpdatePublicKey.xml"))
            {
                if (stream == null) throw new InvalidOperationException("Embedded launcher update trust key is missing.");
                using (StreamReader reader = new StreamReader(stream, Encoding.UTF8))
                    return reader.ReadToEnd();
            }
        }

        private static bool StageAndLaunchUpdate(LauncherUpdate update)
        {
            string target = Path.GetFullPath(Process.GetCurrentProcess().MainModule.FileName);
            string directory = Path.GetDirectoryName(target);
            string stage = Path.Combine(directory, "." + update.FileName + "." + Guid.NewGuid().ToString("N") + ".staged");
            string manifest = Path.Combine(Root, "verified-update-" + Guid.NewGuid().ToString("N") + ".json");
            string helper = Path.Combine(Root, "update-worker-" + Guid.NewGuid().ToString("N") + ".exe");
            try
            {
                Console.WriteLine("Downloading signed launcher update " + update.BuildId + ".");
                try { Download(update.Url, stage, 100L * 1024 * 1024); }
                catch (WebException error)
                {
                    if (!IsTransientNetworkFailure(error)) throw;
                    Console.WriteLine("Launcher update download unavailable; checking cached Dev APK.");
                    return false;
                }
                VerifyHash(stage, update.Digest, SHA256.Create());
                if (new FileInfo(stage).Length < 4096 || File.ReadAllBytes(stage).Take(2).SequenceEqual(new byte[] { 0x4d, 0x5a }) == false ||
                    !VerifyUpdateSignature(ReadUpdatePublicKey(), update.BuildId, update.FileName, update.Digest, update.Signature))
                    throw new InvalidOperationException("Downloaded launcher update failed signature or executable checks.");
                File.WriteAllText(manifest, update.BuildId + "\n" + update.FileName + "\n" + update.Digest + "\n" + update.Signature, new UTF8Encoding(false));
                File.Copy(Process.GetCurrentProcess().MainModule.FileName, helper, false);
                ProcessStartInfo info = new ProcessStartInfo
                {
                    FileName = helper,
                    Arguments = String.Join(" ", new[] { "--apply-update", target, stage, manifest, Process.GetCurrentProcess().Id.ToString(CultureInfo.InvariantCulture) }.Select(Quote).ToArray()),
                    UseShellExecute = false,
                    CreateNoWindow = Console.IsOutputRedirected,
                    WorkingDirectory = directory
                };
                if (Process.Start(info) == null) throw new InvalidOperationException("Could not start verified update worker.");
                Console.WriteLine("Verified update staged; restarting standalone launcher.");
                return true;
            }
            catch
            {
                if (File.Exists(stage)) File.Delete(stage);
                if (File.Exists(manifest)) File.Delete(manifest);
                if (File.Exists(helper)) File.Delete(helper);
                throw;
            }
        }

        private static int ApplyLauncherUpdate(string[] args)
        {
            if (args.Length != 5) throw new InvalidOperationException("Invalid update worker arguments.");
            string target = Path.GetFullPath(args[1]);
            string stage = Path.GetFullPath(args[2]);
            string manifestPath = Path.GetFullPath(args[3]);
            int parentId;
            if (!Int32.TryParse(args[4], NumberStyles.None, CultureInfo.InvariantCulture, out parentId) ||
                !IsValidUpdateWorkerPaths(target, stage))
                throw new InvalidOperationException("Update worker target is outside allowed launcher paths.");

            string[] fields = File.ReadAllLines(manifestPath);
            if (fields.Length != 4 || !VerifyUpdateSignature(ReadUpdatePublicKey(), fields[0], fields[1], fields[2], fields[3]) ||
                HashFile(stage) != fields[2] || Path.GetFileName(stage).IndexOf(fields[0], StringComparison.Ordinal) < 0 ||
                !IsValidLauncherTargetName(target))
                throw new InvalidOperationException("Update worker rejected unsigned or altered content.");
            string backup = Path.Combine(Root, "rollback-" + fields[0] + ".exe");
            bool replaced = false;
            try
            {
                WaitForUpdateParent(parentId);
                if (File.Exists(backup)) throw new InvalidOperationException("Update rollback file already exists.");
                File.Replace(stage, target, backup, true);
                replaced = true;
                ProcessStartInfo start = new ProcessStartInfo
                {
                    FileName = target,
                    Arguments = CleanupArguments(Process.GetCurrentProcess().MainModule.FileName, target, backup, manifestPath, stage, false),
                    UseShellExecute = false,
                    CreateNoWindow = Console.IsOutputRedirected,
                    WorkingDirectory = Path.GetDirectoryName(target)
                };
                if (Process.Start(start) == null) throw new InvalidOperationException("Updated launcher did not start.");
                return 0;
            }
            catch (Exception error)
            {
                if (replaced && File.Exists(backup) && File.Exists(target))
                {
                    string failed = target + "." + Guid.NewGuid().ToString("N") + ".failed";
                    File.Replace(backup, target, failed, true);
                    if (File.Exists(failed)) File.Delete(failed);
                }
                string failure = Path.Combine(Root, "update-failure.txt");
                File.WriteAllText(failure, error.Message);
                ProcessStartInfo resume = new ProcessStartInfo
                {
                    FileName = target,
                    Arguments = CleanupArguments(Process.GetCurrentProcess().MainModule.FileName, target, backup, manifestPath, stage, true),
                    UseShellExecute = false,
                    CreateNoWindow = Console.IsOutputRedirected,
                    WorkingDirectory = Path.GetDirectoryName(target)
                };
                Process.Start(resume);
                return 1;
            }
    }

    private static bool IsValidUpdateWorkerPaths(string target, string stage)
    {
            return IsValidLauncherTargetName(target) &&
                String.Equals(Path.GetDirectoryName(stage), Path.GetDirectoryName(target), StringComparison.OrdinalIgnoreCase) &&
                Regex.IsMatch(Path.GetFileName(stage),
                    @"\A\.WEARTAK-SIM-DEV-[0-9]{8}T[0-9]{9}Z-[0-9a-f]{8}-windows-x86_64\.exe\.[0-9a-f]{32}\.staged\z");
    }

    private static bool IsValidLauncherTargetName(string target)
    {
        return Regex.IsMatch(Path.GetFileName(target),
            @"\AWEARTAK-SIM-DEV(?:-[0-9]{8}T[0-9]{9}Z-[0-9a-f]{8}-windows-x86_64)?\.exe\z");
    }

    private static string CleanupArguments(string helper, string target, string backup, string manifest, string stage, bool resume)
    {
        string[] values = { "--cleanup-update-worker", helper, target, backup, manifest, stage };
        if (resume) values = values.Concat(new[] { "--resume-after-update-failure" }).ToArray();
        return String.Join(" ", values.Select(Quote).ToArray());
    }

    private static void WaitForUpdateParent(int parentId)
    {
        Process parent;
        try { parent = Process.GetProcessById(parentId); }
        catch (ArgumentException) { return; }
        catch (InvalidOperationException) { return; }
        using (parent)
            if (!parent.WaitForExit(120000))
                throw new InvalidOperationException("Original launcher did not exit for update.");
    }

    private static void CleanupUpdateWorker(string helper, string target, string backup, string manifest, string stage)
    {
        string full = Path.GetFullPath(helper);
        string root = Path.GetFullPath(Root).TrimEnd(Path.DirectorySeparatorChar) + Path.DirectorySeparatorChar;
        if (!full.StartsWith(root, StringComparison.OrdinalIgnoreCase) ||
            !Regex.IsMatch(Path.GetFileName(full), @"\Aupdate-worker-[0-9a-f]{32}\.exe\z") ||
            !IsValidLauncherTargetName(Path.GetFullPath(target)) ||
            !Path.GetFullPath(backup).StartsWith(root, StringComparison.OrdinalIgnoreCase) ||
            !Regex.IsMatch(Path.GetFileName(Path.GetFullPath(backup)), @"\Arollback-[0-9]{8}T[0-9]{9}Z-[0-9a-f]{8}\.exe\z") ||
            !Path.GetFullPath(manifest).StartsWith(root, StringComparison.OrdinalIgnoreCase) ||
            !Regex.IsMatch(Path.GetFileName(Path.GetFullPath(manifest)), @"\Averified-update-[0-9a-f]{32}\.json\z") ||
            !String.Equals(Path.GetDirectoryName(Path.GetFullPath(target)), Path.GetDirectoryName(Path.GetFullPath(stage)), StringComparison.OrdinalIgnoreCase) ||
            !Regex.IsMatch(Path.GetFileName(Path.GetFullPath(stage)), @"\A\.WEARTAK-SIM-DEV-[0-9]{8}T[0-9]{9}Z-[0-9a-f]{8}-windows-x86_64\.exe\.[0-9a-f]{32}\.staged\z"))
            throw new InvalidOperationException("Update cleanup paths are outside expected launcher locations.");
        DateTime deadline = DateTime.UtcNow.AddSeconds(30);
        while (File.Exists(full))
        {
            try
            {
                File.Delete(full);
                break;
            }
            catch (IOException)
            {
                if (DateTime.UtcNow >= deadline)
                    throw new InvalidOperationException("Update helper is still in use; cleanup timed out: " + full);
                Thread.Sleep(100);
            }
        }
        foreach (string path in new[] { backup, manifest, stage })
            if (File.Exists(path)) File.Delete(path);
    }

    private static void PublishAdbKeyPair(string generated, string target)
    {
        if (File.Exists(target) || File.Exists(target + ".pub"))
            throw new InvalidOperationException("An ADB key file appeared during setup; no existing key will be replaced.");
        File.Copy(generated, target, false);
        File.Copy(generated + ".pub", target + ".pub", false);
    }

    private sealed class DevAsset
    {
        public string Name;
        public string Url;
        public string Digest;
    }

    private static DevAsset SelectDevAsset(object metadata)
    {
        Dictionary<string, object> release = AsObject(metadata, "Dev release");
        if (Text(release, "tag_name") != "WearTAK-Dev" || !Bool(release, "prerelease") || Bool(release, "draft"))
            throw new InvalidOperationException("Unexpected Dev release metadata.");
        object[] assets = AsArray(release["assets"], "release assets");
        List<Dictionary<string, object>> matches = new List<Dictionary<string, object>>();
        foreach (object value in assets)
        {
            Dictionary<string, object> asset = AsObject(value, "release asset");
            string name = Text(asset, "name");
            if (Regex.IsMatch(name, @"\AWearTAK-Dev-.*provenance", RegexOptions.IgnoreCase))
                throw new InvalidOperationException("Signed Dev provenance is present; this launcher cannot verify its rollout policy.");
            if (Regex.IsMatch(name, @"\AWearTAK-Dev-.*-x86_64\.apk\z", RegexOptions.IgnoreCase)) matches.Add(asset);
        }
        if (matches.Count != 1)
            throw new InvalidOperationException("Expected one x86_64 Dev APK; found " + matches.Count + ". Refusing an ambiguous release.");
        Dictionary<string, object> selected = matches[0];
        string filename = Text(selected, "name");
        string digest = Text(selected, "digest");
        string url = Text(selected, "browser_download_url");
        Uri uri = RequireHttps(url);
        if (Text(selected, "state") != "uploaded" ||
            !Regex.IsMatch(digest, @"\Asha256:[0-9a-fA-F]{64}\z") ||
            !String.Equals(uri.Host, "github.com", StringComparison.OrdinalIgnoreCase) ||
            Uri.UnescapeDataString(uri.AbsolutePath) != "/aegorsuch/weartak-wearos/releases/download/WearTAK-Dev/" + filename)
            throw new InvalidOperationException("Unexpected x86_64 Dev APK metadata.");
        return new DevAsset { Name = filename, Url = url, Digest = digest.Substring(7) };
    }

    private static string ResolveDevApk(out string activity)
    {
        object release;
        try { release = ReadJson(ReleaseApi); }
        catch (WebException error)
        {
            if (!IsTransientNetworkFailure(error)) throw;
            return UseCachedApk(out activity, error.Message);
        }

        DevAsset selected = SelectDevAsset(release);
        string file = Path.Combine(CacheHome, "download-" + Guid.NewGuid().ToString("N") + ".apk");
        try
        {
            Directory.CreateDirectory(CacheHome);
            Console.WriteLine("Downloading " + selected.Name + ".");
            try { Download(selected.Url, file, 250L * 1024 * 1024); }
            catch (WebException error)
            {
                if (!IsTransientNetworkFailure(error)) throw;
                return UseCachedApk(out activity, error.Message);
            }
            VerifyHash(file, selected.Digest, SHA256.Create());
            activity = VerifyDevApk(file);
            PublishCachedApk(file);
            Console.WriteLine("Verified and cached Dev APK SHA-256: " + HashFile(CachedApk) + ".");
            return CachedApk;
        }
        finally { if (File.Exists(file)) File.Delete(file); }
    }

    private static string UseCachedApk(out string activity, string reason)
    {
        return UseCachedApkFrom(CachedApk, out activity, reason);
    }

    private static string UseCachedApkFrom(string path, out string activity, string reason)
    {
        if (!File.Exists(path))
            throw new InvalidOperationException("WearTAK-Dev is unreachable and no previously verified emulator APK is cached. " + reason);
        Console.WriteLine("Network unavailable (" + reason + "); using the last verified cached WearTAK Dev APK.");
        activity = VerifyDevApk(path);
        Console.WriteLine("Cached APK SHA-256: " + HashFile(path) + ".");
        return path;
    }

    private static bool IsTransientNetworkFailure(WebException error)
    {
        HttpWebResponse response = error.Response as HttpWebResponse;
        if (response != null)
        {
            int status = (int)response.StatusCode;
            return status == 408 || status == 429 || status >= 500;
        }
        return error.Status == WebExceptionStatus.NameResolutionFailure ||
            error.Status == WebExceptionStatus.ProxyNameResolutionFailure ||
            error.Status == WebExceptionStatus.ConnectFailure ||
            error.Status == WebExceptionStatus.ConnectionClosed ||
            error.Status == WebExceptionStatus.Timeout ||
            error.Status == WebExceptionStatus.SendFailure ||
            error.Status == WebExceptionStatus.ReceiveFailure ||
            error.Status == WebExceptionStatus.KeepAliveFailure;
    }

    private static void PublishCachedApk(string verifiedDownload)
    {
        Directory.CreateDirectory(CacheHome);
        string staged = Path.Combine(CacheHome, "verified-" + Guid.NewGuid().ToString("N") + ".apk");
        File.Copy(verifiedDownload, staged, false);
        try
        {
            if (File.Exists(CachedApk)) File.Replace(staged, CachedApk, null);
            else File.Move(staged, CachedApk);
        }
        finally { if (File.Exists(staged)) File.Delete(staged); }
    }

    private static string HashFile(string path)
    {
        using (SHA256 sha = SHA256.Create())
        using (FileStream stream = File.OpenRead(path))
            return BitConverter.ToString(sha.ComputeHash(stream)).Replace("-", "").ToLowerInvariant();
    }

    private static string VerifyDevApk(string apk)
    {
        string aapt = Path.Combine(Sdk, @"build-tools\35.0.0\aapt.exe");
        CommandResult details = RunProcess(aapt, new[] { "dump", "badging", apk }, true, null);
        RequireSuccess(details, "APK inspection");
        if (!Regex.IsMatch(details.Output, @"(?m)^package: name='com\.weartak\.wearos\.dev' ") ||
            !Regex.IsMatch(details.Output, @"(?m)^native-code:.*'x86_64'"))
            throw new InvalidOperationException("APK package or native ABI is not the expected emulator Dev build.");
        MatchCollection activities = Regex.Matches(details.Output, @"(?m)^launchable-activity: name='([A-Za-z0-9_.$]+)'");
        if (activities.Count != 1) throw new InvalidOperationException("APK launch activity is missing or ambiguous.");
        string signerTool = Path.Combine(Sdk, @"build-tools\35.0.0\apksigner.bat");
        CommandResult signing = RunBatch(signerTool, new[] { "verify", "--print-certs", apk }, null, true);
        RequireSuccess(signing, "APK signature verification");
        MatchCollection signers = Regex.Matches(signing.Output, @"(?im)^Signer #\d+ certificate SHA-256 digest:\s*([0-9a-f]{64})\s*$");
        if (signers.Count != 1 || !String.Equals(signers[0].Groups[1].Value, SignerSha256, StringComparison.OrdinalIgnoreCase))
            throw new InvalidOperationException("APK signer does not match the pinned WearTAK Dev certificate.");
        return activities[0].Groups[1].Value;
    }

    private static void EnsureAvd()
    {
        string ini = Path.Combine(AvdHome, AvdName + ".ini");
        string expected = Path.GetFullPath(Path.Combine(AvdHome, AvdName + ".avd"));
        if (!File.Exists(ini))
        {
            if (Directory.Exists(expected))
                throw new InvalidOperationException("Incomplete demo AVD directory exists; inspect it before retrying: " + expected);
            Console.WriteLine("Creating dedicated Wear OS demo device.");
            string manager = Path.Combine(Sdk, @"cmdline-tools\latest\bin\avdmanager.bat");
            RequireSuccess(RunBatch(manager, new[] { "create", "avd", "--name", AvdName, "--package", ImageId, "--device", "wearos_large_round" }, null), "AVD creation");
        }
        string[] paths = File.ReadAllLines(ini).Where(line => line.StartsWith("path=", StringComparison.Ordinal)).ToArray();
        if (paths.Length != 1 || !String.Equals(Path.GetFullPath(paths[0].Substring(5)), expected, StringComparison.OrdinalIgnoreCase))
            throw new InvalidOperationException("Demo AVD points outside its dedicated directory.");
        EnableAvdKeyboard(Path.Combine(expected, "config.ini"));
    }

    private static void EnableAvdKeyboard(string config)
    {
        byte[] bytes = File.ReadAllBytes(config);
        bool bom = bytes.Length >= 3 && bytes[0] == 0xef && bytes[1] == 0xbb && bytes[2] == 0xbf;
        var encoding = new System.Text.UTF8Encoding(bom, true);
        string text = encoding.GetString(bytes, bom ? 3 : 0, bytes.Length - (bom ? 3 : 0));
        MatchCollection matches = Regex.Matches(text, @"(?m)^([ \t]*hw\.keyboard[ \t]*=[ \t]*)([^\r\n]*)(\r?)$");
        if (matches.Count > 1) throw new InvalidOperationException("Demo AVD has duplicate keyboard settings.");
        string updated;
        if (matches.Count == 1)
        {
            Match match = matches[0];
            if (String.Equals(match.Groups[2].Value.Trim(), "yes", StringComparison.OrdinalIgnoreCase)) return;
            updated = text.Substring(0, match.Index) + match.Groups[1].Value + "yes" + match.Groups[3].Value
                + text.Substring(match.Index + match.Length);
        }
        else
        {
            string newline = text.Contains("\r\n") ? "\r\n" : "\n";
            updated = text + (text.Length > 0 && !text.EndsWith("\n", StringComparison.Ordinal) ? newline : "")
                + "hw.keyboard = yes" + newline;
        }
        string temp = config + "." + Guid.NewGuid().ToString("N") + ".tmp";
        try
        {
            File.WriteAllText(temp, updated, encoding);
            File.Replace(temp, config, null);
        }
        finally
        {
            if (File.Exists(temp)) File.Delete(temp);
        }
    }

    private static void LaunchAvd(string apk, string activity, string localDnsAddress)
    {
        int adbPort = Enumerable.Range(15037, 101).FirstOrDefault(PortAvailable);
        int consolePort = Enumerable.Range(0, 64).Select(i => 5680 - i * 2)
            .FirstOrDefault(p => PortAvailable(p) && PortAvailable(p + 1));
        if (adbPort == 0 || consolePort == 0) throw new InvalidOperationException("No available isolated ADB or emulator port.");
        string adb = Path.Combine(Sdk, @"platform-tools\adb.exe");
        string emulator = Path.Combine(Sdk, @"emulator\emulator.exe");
        VerifyAdbIsolationSupport(adb);
        Dictionary<string, string> env = new Dictionary<string, string> { { "ANDROID_ADB_SERVER_PORT", adbPort.ToString(CultureInfo.InvariantCulture) } };
        DateTime serverStart = DateTime.Now;
        RequireSuccess(RunProcess(adb, new[] { "-P", adbPort.ToString(), "start-server" }, false, env), "Isolated ADB startup");
        int[] servers = PortOwners(adbPort);
        if (servers.Length != 1) throw new InvalidOperationException("Cannot verify isolated ADB server ownership.");
        Process server = Process.GetProcessById(servers[0]);
        if (!String.Equals(server.MainModule.FileName, adb, StringComparison.OrdinalIgnoreCase) || server.StartTime < serverStart)
            throw new InvalidOperationException("ADB port belongs to an existing server.");
        int serverId = server.Id;
        Console.WriteLine("Dedicated ADB server port: " + adbPort + "; emulator console port: " + consolePort + ".");
        Console.WriteLine("Simulator build: " + BuildInfo.Id + "; Windows: " + Environment.OSVersion +
            "; 64-bit OS/process: " + Environment.Is64BitOperatingSystem + "/" + Environment.Is64BitProcess +
            "; logical processors: " + Environment.ProcessorCount + ".");
        Console.WriteLine("Starting the dedicated Wear OS emulator; first boot can take several minutes.");
        Process process = null;
        try
        {
            bool headless = Environment.GetEnvironmentVariable("WEARTAK_SIM_HEADLESS") == "1";
            process = StartEmulatorProcess(emulator, BuildEmulatorArguments(consolePort, headless, localDnsAddress), env);
            string transport = null;
            bool connectFailed = false;
            DateTime deadline = DateTime.UtcNow.AddMinutes(10);
            while (DateTime.UtcNow < deadline)
            {
                RequireEmulatorRunning(process);
                CheckServer(adbPort, serverId);
                if (OwnsEmulatorPorts(consolePort, process.Id))
                {
                    CommandResult list = RunProcess(adb, new[] { "-P", adbPort.ToString(), "devices", "-l" }, true, env);
                    RequireSuccess(list, "Isolated ADB transport listing");
                    MatchCollection devices = DemoTransports(list.Output, consolePort);
                    if (devices.Count == 0)
                    {
                        CommandResult connection = RunProcess(adb, new[] { "-P", adbPort.ToString(), "connect",
                            "127.0.0.1:" + (consolePort + 1).ToString(CultureInfo.InvariantCulture) }, true, env);
                        connectFailed = connection.ExitCode != 0 ||
                            !(connection.Output.StartsWith("connected to ", StringComparison.Ordinal) ||
                              connection.Output.StartsWith("already connected to ", StringComparison.Ordinal));
                        CheckServer(adbPort, serverId);
                        if (!OwnsEmulatorPorts(consolePort, process.Id))
                            throw new InvalidOperationException("Demo emulator ports changed during connection.");
                        list = RunProcess(adb, new[] { "-P", adbPort.ToString(), "devices", "-l" }, true, env);
                        RequireSuccess(list, "Isolated ADB transport listing");
                        devices = DemoTransports(list.Output, consolePort);
                    }
                    if (devices.Count > 2 || (devices.Count == 2 &&
                        devices[0].Value.Split(new[] { ' ', '\t' }, StringSplitOptions.RemoveEmptyEntries)[0] ==
                        devices[1].Value.Split(new[] { ' ', '\t' }, StringSplitOptions.RemoveEmptyEntries)[0]))
                        throw new InvalidOperationException("Ambiguous demo emulator transports.");
                    if (devices.Count > 0)
                    {
                        transport = devices[0].Groups[1].Value;
                        CommandResult name = Adb(adb, adbPort, transport, env, "shell", "getprop", "ro.boot.qemu.avd_name");
                        if (name.ExitCode == 0 && name.Output.Trim() == AvdName)
                        {
                            CommandResult boot = Adb(adb, adbPort, transport, env, "shell", "getprop", "sys.boot_completed");
                            if (boot.ExitCode == 0 && boot.Output.Trim() == "1") break;
                        }
                    }
                }
                Thread.Sleep(5000);
            }
            if (DateTime.UtcNow >= deadline || transport == null)
                throw new InvalidOperationException(connectFailed
                    ? "Dedicated emulator ADB connection failed or did not finish booting within 10 minutes."
                    : "Dedicated emulator did not finish booting within 10 minutes.");
            Console.WriteLine("Dedicated emulator transport ID: " + transport + ".");
            CheckServer(adbPort, serverId);
            if (!OwnsEmulatorPorts(consolePort, process.Id)) throw new InvalidOperationException("Demo emulator ports changed before install.");
            Console.WriteLine("Installing verified WearTAK Dev on the dedicated emulator.");
            RequireSuccess(Adb(adb, adbPort, transport, env, "install", "-r", apk), "WearTAK Dev installation");
            CheckServer(adbPort, serverId);
            if (!OwnsEmulatorPorts(consolePort, process.Id)) throw new InvalidOperationException("Demo emulator ports changed before launch.");
            RequireSuccess(Adb(adb, adbPort, transport, env, "shell", "am", "start", "-n", PackageName + "/" + activity), "WearTAK Dev launch");
            Console.WriteLine("WearTAK Dev is running. Close the emulator to exit.");
            process.WaitForExit();
            RequireSuccess(new CommandResult { ExitCode = process.ExitCode },
                "Emulator (see emulator output above)");
        }
        finally
        {
            if (process != null && !process.HasExited)
                Console.Error.WriteLine("The dedicated demo emulator is still running; close it before retrying.");
            else if (!server.HasExited)
            {
                server.Kill();
                server.WaitForExit();
            }
            if (process != null) process.Dispose();
            server.Dispose();
        }
    }

    private static Process StartEmulatorProcess(string path, string[] args, Dictionary<string, string> env)
    {
        Console.WriteLine("Emulator arguments: " + String.Join(" ", args));
        Process process = StartProcess(path, args, true, env, false, false, true);
        process.OutputDataReceived += (sender, eventArgs) =>
        {
            if (eventArgs.Data != null) WriteEmulatorOutput("stdout", eventArgs.Data);
        };
        process.ErrorDataReceived += (sender, eventArgs) =>
        {
            if (eventArgs.Data != null) WriteEmulatorOutput("stderr", eventArgs.Data);
        };
        process.BeginOutputReadLine();
        process.BeginErrorReadLine();
        return process;
    }

    private static void WriteEmulatorOutput(string stream, string line)
    {
        string profile = Environment.GetFolderPath(Environment.SpecialFolder.UserProfile);
        if (!String.IsNullOrEmpty(profile)) line = line.Replace(profile, "%USERPROFILE%");
        Console.WriteLine("[emulator " + stream + "] " + line);
    }

    private static void RequireEmulatorRunning(Process process)
    {
        process.Refresh();
        if (!process.HasExited) return;
        process.WaitForExit();
        throw new InvalidOperationException("Emulator exited before boot, code " + process.ExitCode +
            ". Copy the console text, including [emulator stdout/stderr] lines above. " +
            "For acceleration errors, see https://developer.android.com/studio/run/emulator-acceleration");
    }

    private static MatchCollection DemoTransports(string output, int consolePort)
    {
        string serial = @"(?:emulator-" + consolePort.ToString(CultureInfo.InvariantCulture) +
            @"|127\.0\.0\.1:" + (consolePort + 1).ToString(CultureInfo.InvariantCulture) + ")";
        return Regex.Matches(output, @"(?m)^" + serial + @"[ \t]+device[ \t]+[^\r\n]*\btransport_id:(\d+)\b");
    }

    private static string[] BuildEmulatorArguments(int consolePort, bool headless, string localDnsAddress)
    {
        List<string> args = new List<string> { "-avd", AvdName, "-port", consolePort.ToString(CultureInfo.InvariantCulture), "-no-snapshot-load" };
        if (localDnsAddress != null) { args.Add("-dns-server"); args.Add(localDnsAddress); }
        if (headless) args.Add("-no-window");
        return args.ToArray();
    }

    private static CommandResult Adb(string adb, int port, string transport, Dictionary<string, string> env, params string[] args)
    {
        return RunProcess(adb, new[] { "-P", port.ToString(), "-t", transport }.Concat(args).ToArray(), true, env);
    }

    private static void CheckServer(int port, int id)
    {
        int[] owners = PortOwners(port);
        if (owners.Length != 1 || owners[0] != id) throw new InvalidOperationException("Isolated ADB server changed.");
    }

    private static bool OwnsEmulatorPorts(int port, int processId)
    {
        foreach (int candidate in new[] { port, port + 1 })
        {
            int[] owners = PortOwners(candidate);
            if (owners.Length == 0) return false;
            foreach (int owner in owners)
                if (!DescendsFrom(owner, processId))
                    throw new InvalidOperationException("Emulator port " + candidate + " belongs to another process.");
        }
        return true;
    }

    private static bool DescendsFrom(int processId, int ancestorId)
    {
        HashSet<int> visited = new HashSet<int>();
        while (processId > 0 && visited.Add(processId))
        {
            if (processId == ancestorId) return true;
            using (ManagementObjectSearcher search = new ManagementObjectSearcher("SELECT ParentProcessId FROM Win32_Process WHERE ProcessId=" + processId))
            using (ManagementObjectCollection results = search.Get())
            {
                ManagementObject info = results.Cast<ManagementObject>().FirstOrDefault();
                if (info == null) return false;
                processId = Convert.ToInt32(info["ParentProcessId"], CultureInfo.InvariantCulture);
                info.Dispose();
            }
        }
        return false;
    }

    private static bool PortAvailable(int port)
    {
        return PortOwners(port).Length == 0;
    }

    [DllImport("iphlpapi.dll", SetLastError = true)]
    private static extern uint GetExtendedTcpTable(IntPtr table, ref int size, bool order, int family, int tableClass, int reserved);

    [StructLayout(LayoutKind.Sequential)]
    private struct TcpRow4
    {
        public uint state, localAddress, localPort, remoteAddress, remotePort, processId;
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct TcpRow6
    {
        [MarshalAs(UnmanagedType.ByValArray, SizeConst = 16)] public byte[] localAddress;
        public uint localScope, localPort;
        [MarshalAs(UnmanagedType.ByValArray, SizeConst = 16)] public byte[] remoteAddress;
        public uint remoteScope, remotePort, state, processId;
    }

    private static int[] PortOwners(int port)
    {
        return PortOwners(port, 2).Concat(PortOwners(port, 23)).Distinct().ToArray();
    }

    private static IEnumerable<int> PortOwners(int port, int family)
    {
        int size = 0;
        uint result = GetExtendedTcpTable(IntPtr.Zero, ref size, false, family, 3, 0);
        if (result != 122) throw new InvalidOperationException("Cannot inspect TCP port ownership: " + result);
        IntPtr buffer = Marshal.AllocHGlobal(size);
        try
        {
            result = GetExtendedTcpTable(buffer, ref size, false, family, 3, 0);
            if (result != 0) throw new InvalidOperationException("Cannot inspect TCP port ownership: " + result);
            int count = Marshal.ReadInt32(buffer);
            int rowSize = Marshal.SizeOf(family == 2 ? typeof(TcpRow4) : typeof(TcpRow6));
            List<int> owners = new List<int>();
            for (int i = 0; i < count; i++)
            {
                IntPtr pointer = IntPtr.Add(buffer, 4 + i * rowSize);
                uint localPort, processId;
                if (family == 2)
                {
                    TcpRow4 row = (TcpRow4)Marshal.PtrToStructure(pointer, typeof(TcpRow4));
                    localPort = row.localPort; processId = row.processId;
                }
                else
                {
                    TcpRow6 row = (TcpRow6)Marshal.PtrToStructure(pointer, typeof(TcpRow6));
                    localPort = row.localPort; processId = row.processId;
                }
                int decoded = (int)(((localPort & 0xff) << 8) | ((localPort >> 8) & 0xff));
                if (decoded == port) owners.Add((int)processId);
            }
            return owners;
        }
        finally { Marshal.FreeHGlobal(buffer); }
    }

    private sealed class CommandResult
    {
        public int ExitCode;
        public string Output;
    }

    private static CommandResult RunBatch(string path, string[] args, Dictionary<string, string> env, bool capture = false, bool acceptLicenses = false)
    {
        if (new[] { path }.Concat(args).Any(value => value.IndexOfAny(new[] { '%', '!', '^', '&', '|', '<', '>', '(', ')' }) >= 0))
            throw new InvalidOperationException("Batch command paths or arguments contain unsupported shell metacharacters.");
        string command = "\"" + Quote(path) + " " + String.Join(" ", args.Select(Quote).ToArray()) + "\"";
        string cmd = Path.Combine(Environment.SystemDirectory, "cmd.exe");
        string[] cmdArgs = { "/d", "/v:off", "/s", "/c", command };
        return capture ? RunProcess(cmd, cmdArgs, true, env, true) : RunInteractiveProcess(cmd, cmdArgs, env, acceptLicenses);
    }

    private static CommandResult RunInteractiveProcess(string path, string[] args, Dictionary<string, string> env, bool acceptLicenses)
    {
        using (Process process = StartProcess(path, args, false, env, true, true))
        {
            process.ErrorDataReceived += (sender, eventArgs) =>
            {
                if (eventArgs.Data != null) Console.Error.WriteLine(eventArgs.Data);
            };
            process.BeginErrorReadLine();
            StringBuilder tail = new StringBuilder();
            int character;
            bool inputClosed = false;
            while ((character = process.StandardOutput.Read()) != -1)
            {
                char value = (char)character;
                Console.Write(value);
                tail.Append(value);
                if (tail.Length > 256) tail.Remove(0, tail.Length - 256);
                if (!inputClosed && Regex.IsMatch(tail.ToString(), @"(?i)(\([yn]/[yn]\)|\[[yn]/[yn]\]|\[no\])\z"))
                {
                    bool? answer = acceptLicenses ? true : ReadYesNo("\nAnswer");
                    if (acceptLicenses) Console.WriteLine(" y");
                    if (!answer.HasValue)
                    {
                        process.StandardInput.Close();
                        inputClosed = true;
                    }
                    else
                    {
                        process.StandardInput.WriteLine(answer.Value ? "y" : "n");
                        process.StandardInput.Flush();
                    }
                    tail.Length = 0;
                }
            }
            process.WaitForExit();
            if (inputClosed) throw new InvalidOperationException("Interactive SDK input ended before setup was complete.");
            return new CommandResult { ExitCode = process.ExitCode, Output = "" };
        }
    }

    private static CommandResult RunProcess(string path, string[] args, bool capture, Dictionary<string, string> env, bool rawLast = false)
    {
        using (Process process = StartProcess(path, args, capture, env, rawLast))
        {
            string output = capture ? process.StandardOutput.ReadToEnd() : "";
            process.WaitForExit();
            return new CommandResult { ExitCode = process.ExitCode, Output = output };
        }
    }

    private static Process StartProcess(string path, string[] args, bool capture, Dictionary<string, string> env, bool rawLast = false, bool interactive = false, bool captureError = false)
    {
        ProcessStartInfo info = new ProcessStartInfo();
        info.FileName = path;
        info.Arguments = String.Join(" ", rawLast ? args : args.Select(Quote).ToArray());
        info.UseShellExecute = false;
        info.CreateNoWindow = true;
        info.RedirectStandardOutput = capture || interactive;
        info.RedirectStandardInput = interactive;
        info.RedirectStandardError = interactive || captureError;
        info.EnvironmentVariables["JAVA_HOME"] = JavaHome;
        info.EnvironmentVariables["PATH"] = Path.Combine(JavaHome, "bin") + Path.PathSeparator + Environment.GetEnvironmentVariable("PATH");
        info.EnvironmentVariables["ANDROID_HOME"] = Sdk;
        info.EnvironmentVariables["ANDROID_SDK_ROOT"] = Sdk;
        info.EnvironmentVariables["ANDROID_USER_HOME"] = AndroidHome;
        info.EnvironmentVariables["ANDROID_EMULATOR_HOME"] = AndroidHome;
        info.EnvironmentVariables["ANDROID_AVD_HOME"] = AvdHome;
        info.EnvironmentVariables["ADB_USB"] = "0";
        info.EnvironmentVariables["ADB_MDNS"] = "0";
        info.EnvironmentVariables["ADB_EMU"] = "0";
        foreach (string key in new[] { "ANDROID_SDK_HOME", "ANDROID_PREFS_ROOT", "ADB_SERVER_SOCKET", "ADB_VENDOR_KEYS", "ANDROID_SERIAL", "JAVA_TOOL_OPTIONS", "_JAVA_OPTIONS", "JDK_JAVA_OPTIONS" })
            info.EnvironmentVariables.Remove(key);
        if (env != null) foreach (KeyValuePair<string, string> pair in env) info.EnvironmentVariables[pair.Key] = pair.Value;
        Process process = Process.Start(info);
        if (process == null) throw new InvalidOperationException("Could not start " + path);
        return process;
    }

    private static string Quote(string value)
    {
        if (value.IndexOf('"') >= 0 || value.IndexOf('\r') >= 0 || value.IndexOf('\n') >= 0)
            throw new InvalidOperationException("Invalid process argument.");
        return "\"" + value + "\"";
    }

    private static void RequireSuccess(CommandResult result, string operation)
    {
        if (result.ExitCode != 0) throw new InvalidOperationException(operation + " failed with exit code " + result.ExitCode + ".");
    }

    private static object ReadJson(string url)
    {
        using (MemoryStream data = new MemoryStream())
        {
            DownloadTo(url, data, 2 * 1024 * 1024);
            return Json.DeserializeObject(Encoding.UTF8.GetString(data.ToArray()));
        }
    }

    private static void Download(string url, string destination, long limit)
    {
        using (FileStream stream = new FileStream(destination, FileMode.CreateNew, FileAccess.Write, FileShare.None))
            DownloadTo(url, stream, limit);
    }

    private static void DownloadTo(string url, Stream target, long limit)
    {
        Uri uri = RequireHttps(url);
        for (int redirect = 0; redirect < 10; redirect++)
        {
            HttpWebRequest request = (HttpWebRequest)WebRequest.Create(uri);
            request.AllowAutoRedirect = false;
            request.UserAgent = "WEARTAK-SIM-DEV";
            request.Timeout = 30000;
            request.ReadWriteTimeout = 30000;
            using (HttpWebResponse response = (HttpWebResponse)request.GetResponse())
            {
                int status = (int)response.StatusCode;
                if (status >= 300 && status < 400)
                {
                    string location = response.Headers["Location"];
                    if (String.IsNullOrEmpty(location)) throw new InvalidOperationException("Download redirect has no destination.");
                    uri = RequireHttps(new Uri(uri, location).AbsoluteUri);
                    continue;
                }
                if (status != 200) throw new InvalidOperationException("Download failed with HTTP " + status + ".");
                if (response.ContentLength > limit) throw new InvalidOperationException("Download exceeds size limit.");
                using (Stream input = response.GetResponseStream())
                {
                    byte[] buffer = new byte[32768];
                    long total = 0;
                    int count;
                    while ((count = input.Read(buffer, 0, buffer.Length)) != 0)
                    {
                        total += count;
                        if (total > limit) throw new InvalidOperationException("Download exceeds size limit.");
                        target.Write(buffer, 0, count);
                    }
                }
                return;
            }
        }
        throw new InvalidOperationException("Too many download redirects.");
    }

    private static Uri RequireHttps(string value)
    {
        Uri uri;
        if (!Uri.TryCreate(value, UriKind.Absolute, out uri) || uri.Scheme != Uri.UriSchemeHttps ||
            !String.IsNullOrEmpty(uri.UserInfo) || !String.IsNullOrEmpty(uri.Fragment))
            throw new InvalidOperationException("Download URL must be HTTPS without credentials or fragment.");
        return uri;
    }

    private static void VerifyHash(string path, string expected, HashAlgorithm algorithm)
    {
        using (algorithm)
        using (FileStream stream = File.OpenRead(path))
        {
            string actual = BitConverter.ToString(algorithm.ComputeHash(stream)).Replace("-", "");
            if (!String.Equals(actual, expected, StringComparison.OrdinalIgnoreCase))
                throw new InvalidOperationException("Downloaded file checksum does not match trusted metadata.");
        }
    }

    private static void ExtractZip(string archive, string destination)
    {
        Directory.CreateDirectory(destination);
        string root = Path.GetFullPath(destination).TrimEnd(Path.DirectorySeparatorChar) + Path.DirectorySeparatorChar;
        using (ZipArchive zip = ZipFile.OpenRead(archive))
        {
            long total = 0;
            foreach (ZipArchiveEntry entry in zip.Entries)
            {
                if (entry.Length > 2L * 1024 * 1024 * 1024 - total)
                    throw new InvalidOperationException("Archive exceeds extraction size limit.");
                total += entry.Length;
                string path = Path.GetFullPath(Path.Combine(root, entry.FullName.Replace('/', Path.DirectorySeparatorChar)));
                if (!path.StartsWith(root, StringComparison.OrdinalIgnoreCase) ||
                    ((entry.ExternalAttributes >> 16) & 0xf000) == 0xa000)
                    throw new InvalidOperationException("Archive contains an unsafe path or symbolic link.");
                if (entry.FullName.EndsWith("/", StringComparison.Ordinal))
                    Directory.CreateDirectory(path);
                else
                {
                    Directory.CreateDirectory(Path.GetDirectoryName(path));
                    using (Stream input = entry.Open())
                    using (FileStream output = new FileStream(path, FileMode.CreateNew, FileAccess.Write, FileShare.None))
                        input.CopyTo(output);
                }

            }
        }
    }

    private static void VerifyAdbIsolationSupport(string adb)
    {
        CommandResult version = RunProcess(adb, new[] { "version" }, true, null);
        RequireSuccess(version, "ADB version check");
        Match match = Regex.Match(version.Output, @"(?m)^Version (\d+)\.");
        if (!match.Success || Int32.Parse(match.Groups[1].Value, CultureInfo.InvariantCulture) < 37)
            throw new InvalidOperationException("ADB 37 or newer is required for isolated transport controls.");
        string bytes = Encoding.ASCII.GetString(File.ReadAllBytes(adb));
        if (!bytes.Contains("ADB_USB") || !bytes.Contains("ADB_MDNS") || !bytes.Contains("ADB_EMU"))
            throw new InvalidOperationException("ADB transport isolation controls are unavailable.");
    }

    private static string NewOwnedDirectory()
    {
        string path = Path.Combine(Root, ".setup-" + Guid.NewGuid().ToString("N"));
        if (Directory.Exists(path) || File.Exists(path)) throw new InvalidOperationException("Temporary setup path already exists.");
        Directory.CreateDirectory(path);
        return path;
    }

    private static Dictionary<string, object> AsObject(object value, string description)
    {
        Dictionary<string, object> result = value as Dictionary<string, object>;
        if (result == null) throw new InvalidOperationException("Invalid " + description + ".");
        return result;
    }

    private static object[] AsArray(object value, string description)
    {
        object[] result = value as object[];
        if (result == null) throw new InvalidOperationException("Invalid " + description + ".");
        return result;
    }

    private static string Text(Dictionary<string, object> value, string key)
    {
        object item;
        string result;
        if (!value.TryGetValue(key, out item) || (result = item as string) == null)
            throw new InvalidOperationException("Missing or invalid metadata field: " + key);
        return result;
    }

    private static bool Bool(Dictionary<string, object> value, string key)
    {
        object item;
        if (!value.TryGetValue(key, out item) || !(item is bool))
            throw new InvalidOperationException("Missing or invalid metadata field: " + key);
        return (bool)item;
    }
}
