namespace NoraProxy.Windows.Core;

internal enum WindowsSettingSection { Appearance, General, FullScreen, Privacy, Reports, Update }

/// Index actual Settings destinations; each term must match in the same section.
internal static class WindowsSettingsSearch
{
    private static readonly (WindowsSettingSection Section, string Words)[] Sections =
    [
        (WindowsSettingSection.Appearance, "ظاهر برنامه تم روشن تاریک دستگاه پوسته Appearance theme light dark system"),
        (WindowsSettingSection.General, "عمومی شروع با پنجره کمینه شده کوچک اجرا نوار وظیفه General minimized launch window"),
        (WindowsSettingSection.FullScreen, "تمام صفحه حالت نمایش F11 Fullscreen full screen"),
        (WindowsSettingSection.Privacy, "حریم خصوصی حفاظت شبکه محافظت تونل مسیریابی Xray دامنه های مستقیم استثنای برنامه شبکه محلی Privacy routing split tunnel direct apps"),
        (WindowsSettingSection.Reports, "مرکز گزارش‌ها ثبت محلی خطا گزارش دائمی همیشه روشن کپی ذخیره Reports diagnostics logging local"),
        (WindowsSettingSection.Update, "به‌روزرسانی برنامه بروزرسانی بروز رسانی آپدیت نسخه جدید نسخه بتا پیش نمایش بررسی دانلود Update beta preview release")
    ];

    private static readonly (WindowsSettingSection Section, string Words)[] Index = Sections
        .Select(row => (row.Section, Fold(row.Words).Replace(" ", ""))).ToArray();

    internal static IReadOnlyList<WindowsSettingSection> Find(string? query)
    {
        if (string.IsNullOrWhiteSpace(query)) return Index.Select(row => row.Section).ToArray();
        // Keep the search locally bounded and do not silently turn unsupported punctuation into a match-all.
        if (query.Length > 120) return [];
        var terms = Fold(query).Split(' ', StringSplitOptions.RemoveEmptyEntries);
        if (terms.Length == 0) return [];
        return Index.Where(row => terms.All(term => row.Words.Contains(term, StringComparison.Ordinal)))
            .Select(row => row.Section).ToArray();
    }

    private static string Fold(string value)
    {
        var result = new System.Text.StringBuilder(value.Length);
        foreach (var original in value)
        {
            var category = char.GetUnicodeCategory(original);
            if (category is System.Globalization.UnicodeCategory.Format or
                System.Globalization.UnicodeCategory.NonSpacingMark or
                System.Globalization.UnicodeCategory.SpacingCombiningMark or
                System.Globalization.UnicodeCategory.EnclosingMark || original == '\u0640') continue;
            char c = original switch
            {
                'ي' or 'ى' => 'ی',
                'ك' => 'ک',
                'أ' or 'إ' or 'آ' or 'ٱ' => 'ا',
                'ة' or 'ۀ' or 'ە' => 'ه',
                >= '۰' and <= '۹' => (char)('0' + original - '۰'),
                >= '٠' and <= '٩' => (char)('0' + original - '٠'),
                _ => char.ToLowerInvariant(original)
            };
            result.Append(char.IsLetterOrDigit(c) ? c : ' ');
        }
        return result.ToString();
    }
}
