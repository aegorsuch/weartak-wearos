using System;
using System.Runtime.InteropServices;

internal static class ConsoleChild
{
    [DllImport("kernel32.dll")]
    private static extern IntPtr GetConsoleWindow();

    private static void Main(string[] args)
    {
        Console.WriteLine("console-window=" + (GetConsoleWindow() != IntPtr.Zero));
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
