using System;
using System.Runtime.InteropServices;

internal static class ConsoleChild
{
    [DllImport("kernel32.dll")]
    private static extern IntPtr GetConsoleWindow();

    private static void Main(string[] args)
    {
        Console.WriteLine("console-window=" + (GetConsoleWindow() != IntPtr.Zero));
        if (args.Length != 0)
        {
            Console.Write("Accept? (y/N): ");
            Console.WriteLine("response=" + Console.ReadLine());
        }
    }
}
