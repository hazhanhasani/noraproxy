using NoraProxy.Windows.Core;

internal static class WindowsSettingsSearchTests
{
    internal static void Run()
    {
        var all = Enum.GetValues<WindowsSettingSection>();
        Assert(WindowsSettingsSearch.Find(null).SequenceEqual(all) &&
               WindowsSettingsSearch.Find(" \u2002 ").SequenceEqual(all), "Cleared search did not restore default order.");
        Assert(WindowsSettingsSearch.Find("پنجره كَمينه").SequenceEqual([WindowsSettingSection.General]),
            "Persian/Arabic variants did not match General.");
        Assert(WindowsSettingsSearch.Find("به روز رسانی بتا").SequenceEqual([WindowsSettingSection.Update]) &&
               WindowsSettingsSearch.Find("بروزرسانی").SequenceEqual([WindowsSettingSection.Update]) &&
               WindowsSettingsSearch.Find("UPDATE bETA").SequenceEqual([WindowsSettingSection.Update]),
            "Spacing, spelling or case normalization failed.");
        Assert(WindowsSettingsSearch.Find("تمام‌صفحه").SequenceEqual([WindowsSettingSection.FullScreen]) &&
               WindowsSettingsSearch.Find("F۱۱").SequenceEqual([WindowsSettingSection.FullScreen]),
            "Joiners or Persian digits did not match a real full-screen control.");
        Assert(WindowsSettingsSearch.Find("مسیریابی xray").SequenceEqual([WindowsSettingSection.Privacy]) &&
               WindowsSettingsSearch.Find("ثبت محلى گزارش").SequenceEqual([WindowsSettingSection.Reports]),
            "Backed detail panels were not discoverable.");
        Assert(WindowsSettingsSearch.Find("beta گزارش").Count == 0 &&
               WindowsSettingsSearch.Find("!!!").Count == 0 &&
               WindowsSettingsSearch.Find(new string('a', 121)).Count == 0 &&
               WindowsSettingsSearch.Find("تنظیم زبان").Count == 0,
            "Mixed unrelated, unsupported, or invalid searches exposed incorrect sections.");
        Console.WriteLine("Windows Settings search order, Persian variants and real destination filters passed.");
    }

    private static void Assert(bool condition, string message)
    {
        if (!condition) throw new Exception(message);
    }
}
