using System.Globalization;

namespace NoraProxy.Windows.Core;

internal enum DynamicSeason { Spring, Summer, Autumn, Winter }
internal enum DynamicDaypart { Dawn, Sunrise, Morning, Noon, Afternoon, Sunset, Evening, Midnight }
internal enum DynamicOccasion { None, Yalda, Nowruz, NewYear }

// This value is presentation-only. It contains no location, account or connection data.
internal readonly record struct DynamicThemeScene(
    DynamicSeason Season, DynamicDaypart Daypart, DynamicOccasion Occasion)
{
    internal int PersianMonth { get; init; }
    internal int PersianDay { get; init; }
    internal int EsfandLength { get; init; }
}

internal static class WindowsDynamicThemePolicy
{
    // 'local' is the device wall time. Preserve it as supplied; do not infer from IP/VPN.
    internal static DynamicThemeScene Resolve(DateTime local, double? latitude = null)
    {
        var season = local.Month switch
        {
            >= 3 and <= 5 => DynamicSeason.Spring,
            >= 6 and <= 8 => DynamicSeason.Summer,
            >= 9 and <= 11 => DynamicSeason.Autumn,
            _ => DynamicSeason.Winter
        };
        if (latitude is >= -90 and < 0)
            season = (DynamicSeason)(((int)season + 2) % 4);

        var daypart = local.Hour switch
        {
            < 5 => DynamicDaypart.Midnight,
            < 6 => DynamicDaypart.Dawn,
            < 7 => DynamicDaypart.Sunrise,
            < 11 => DynamicDaypart.Morning,
            < 14 => DynamicDaypart.Noon,
            < 17 => DynamicDaypart.Afternoon,
            < 19 => DynamicDaypart.Sunset,
            < 23 => DynamicDaypart.Evening,
            _ => DynamicDaypart.Midnight
        };
        var persian = new PersianCalendar();
        var occasion = DynamicOccasion.None;
        int month = 0, day = 0, length = 0;
        if (local >= persian.MinSupportedDateTime)
        {
            month = persian.GetMonth(local);
            day = persian.GetDayOfMonth(local);
            if (month == 12 && day >= 22) length = persian.GetDaysInMonth(persian.GetYear(local), 12);
            if ((month == 9 && day == 30 && local.Hour >= 18) ||
                (month == 10 && day == 1 && local.Hour < 6))
                occasion = DynamicOccasion.Yalda;
            else if (month == 1 && day <= 3)
                occasion = DynamicOccasion.Nowruz;
        }
        if (occasion == DynamicOccasion.None && ((local.Month == 1 && local.Day == 1) ||
            (local.Month == 12 && local.Day == 31 && local.Hour >= 18)))
            occasion = DynamicOccasion.NewYear;

        return new DynamicThemeScene(season, daypart, occasion) { PersianMonth = month, PersianDay = day, EsfandLength = length };
    }
}
