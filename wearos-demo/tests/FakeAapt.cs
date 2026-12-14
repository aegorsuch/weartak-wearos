using System;
using System.IO;

internal static class FakeAapt
{
    private static void Main()
    {
        Console.Write(File.ReadAllText(Environment.GetEnvironmentVariable("WEARTAK_TEST_BADGING")));
    }
}
