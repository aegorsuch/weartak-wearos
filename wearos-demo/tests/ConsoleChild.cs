using System;
using System.Runtime.InteropServices;

internal static class ConsoleChild
{
    [DllImport("kernel32.dll")]
    private static extern IntPtr GetConsoleWindow();

    private static void Main(string[] args)
    {
        Console.WriteLine("console-window=" + (GetConsoleWindow() != IntPtr.Zero));
        if (args.Length != 0 && args[0] == "acceleration-timeout")
        {
            System.Threading.Thread.Sleep(10000);
            return;
        }
        if (args.Length != 0 && args[0] == "acceleration-check")
        {
            Console.WriteLine("accel:\n0\nWHPX is installed and usable.\naccel");
            Console.Error.WriteLine("fixture profile=" + Environment.GetFolderPath(Environment.SpecialFolder.UserProfile));
            return;
        }
        if (args.Length != 0 && args[0] == "emulator-failure")
        {
            for (int i = 0; i < 2048; i++)
            {
                Console.WriteLine("startup progress " + i);
                Console.Error.WriteLine("graphics diagnostic " + i);
            }
            Console.Error.WriteLine("fixture profile=" + Environment.GetFolderPath(Environment.SpecialFolder.UserProfile));
            Console.Error.WriteLine("ERROR: x86_64 emulation requires hardware acceleration.");
            Environment.Exit(1);
        }
        if (args.Length != 0 && args[0] == "emulator-success")
        {
            Console.WriteLine("emulator fixture completed");
            return;
        }
        if (args.Length != 0 && args[0] == "licenses")
        {
            foreach (string prompt in new[] { "(y/N)", "[no]", "[y/N]" })
            {
                Console.Write("License " + prompt);
                string answer = Console.ReadLine();
                Console.WriteLine(" response=" + answer);
                if (answer != "y") Environment.Exit(1);
            }
            return;
        }
        if (args.Length != 0)
        {
            Console.Write(args[0] == "no-default" ? "Accept? [no]: " :
                args[0] == "bracket" ? "Accept? [y/N]: " : "Accept? (y/N): ");
            Console.WriteLine("response=" + Console.ReadLine());
        }
    }
}
