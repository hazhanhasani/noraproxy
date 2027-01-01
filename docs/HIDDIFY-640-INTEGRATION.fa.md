# مسیر یکپارچه‌سازی Hiddify 6.4.0 با NoraProxy

**وضعیت:** بررسی واقعی نامزد هسته و ABI انجام شد؛ هنوز هیچ باینری هیدیفای در APK نورا قرار نگرفته و هیچ پروتکل تازه‌ای در رابط اتصال فعال نشده است.

## نسخه و منشأ

- [برنامهٔ پایدار 6.4.0](https://github.com/hiddify/hiddify-app/releases/tag/v6.4.0)، 2026-12-31 23:39:21 UTC؛ commit `0af5e59628fba998e25d5d269b373a0681169e9f`.
- [هستهٔ 6.4.0](https://github.com/hiddify/hiddify-core/releases/tag/v6.4.0)، commit `6eb98df9025ac8f230bd9bbb9419db2b5de0ff4c` دقیقاً submodule نسخهٔ برنامه است.
- زیرمجموعهٔ hiddify-sing-box `02d2e32910641500e1192910556f316798cbc91c` و ray2sing `71a0c8fc8c3b6b763b399503fe158c649a1efeda`.
- برخلاف مجوز نسخه‌های قبلی، فایل‌های LICENSE.md دقیق همین tag برای app و core متن GPLv3 هستند؛ [برنامه](https://github.com/hiddify/hiddify-app/blob/v6.4.0/LICENSE.md)، [هسته](https://github.com/hiddify/hiddify-core/blob/v6.4.0/LICENSE.md). sing-box زیرمجموعه GPLv3-or-later به‌همراه محدودیت نام/وابستگی و ray2sing CC0 است. این بررسی فقط همین فایل‌های نسخه‌دار را پوشش می‌دهد؛ پیش از توزیع، تمام وابستگی‌های لینک‌شده، notices، سورس متناظر و حقوق برند باید ممیزی شوند. NoraProxy نام و ظاهر مستقل خود را حفظ می‌کند.

## بررسی عملی

`scripts/hiddify_640_candidate.py` فقط آرشیوهای رسمی محلی را با SHA-256 ثبت‌شده بررسی می‌کند. نسخه و شناسهٔ واقعی باینری و ۴ ABI و کلاس‌های bridge در AAR تأیید می‌شوند. parser رسمی با ۵ ورودی مصنوعی loopback (VLESS، Trojan، Hysteria2، TUIC، AnyTLS) اجرا و schema آن بررسی شده است. این اتصال واقعی یا آزمون تونل نیست.

آرشیو رسمی: [Linux glibc](https://github.com/hiddify/hiddify-core/releases/download/v6.4.0/hiddify-core-linux-amd64-glibc.tar.gz)، [Android AAR](https://github.com/hiddify/hiddify-core/releases/download/v6.4.0/hiddify-lib-android.tar.gz).

ساختار bridge شامل Native، PlatformInterface، TunOptions و HiddifyCoreKt است. کتابخانه‌های AAR حدود ۱۶۹٬۱۳۵٬۱۳۲ بایت فشرده (۴۰ تا ۴۴ مگابایت برای هر ABI) هستند؛ به همراه APK کامل فعلی از سقف دانلود امن OTA فعلی ۲۰۰MiB عبور می‌کند. ابتدا نسخهٔ ABI اختصاصی با موتور دوگانه آزمایش شود؛ برای Full باید بودجهٔ حجم و مسیر ارتقای هم‌نوع با حفظ امضا تعریف گردد. افزودن فایل حجیم به مخزن یا تغییر سقف OTA بدون کنترل هزینه و تست ممنوع است.

## مراحل اجرایی قابل‌آزمایش

1. **بررسی bridge و قرارداد موتور:** یک API داخلی با انتخاب Xray یا Hiddify برای هر پروفایل، یک مالک TUN و abstraction توقف/اتصال/وضعیت، مدیریت coroutine و timeout؛ هر پروتکل تا تأیید اتصال غیرفعال بماند. Xray فعلی مسیر پیش‌فرض حفظ شود.
2. **آزمون Android:** اضافه کردن وابستگی AAR با pin و checksum در build opt-in نه نسخهٔ پایدار؛ adapter برای VpnService، protectSocket، DNS، TUN، تغییر شبکه، rotation، process death و Always-on. AVD آزمایشی به endpoint loopback کنترل‌شده؛ عدم تغییر تنظیمات اتصال واقعی کاربران.
3. **فرمت اشتراک:** V2Ray plain/base64، sing-box و Clash Meta parser در sandbox؛ جلوگیری از اجرای قواعد/اسکریپت غیرمجاز، عدم حذف TLS/transport/security metadata، import و export دقیق با تست. هویت و شمارش per-config ثابت بماند.
4. **پروتکل‌ها:** ابتدا Hysteria2/TUIC/AnyTLS و SSH، سپس سایر گزینه‌های upstream به تفکیک قابلیت واقعی موتور و مجوز سرویس؛ از نمایش یا فعال‌سازی صوری اجتناب شود.
5. **قابلیت‌های شبکه‌ای:** DNS/IPv4/IPv6 leak و قطع اضطراری، VPN/Proxy و شبکهٔ محلی، قواعد مسیریابی منطقه‌ای، با تست و حفظ حریم خصوصی؛ آزمایش فقط در ورود واقعی یا درخواست کاربر. WARP/Psiphon یا سرویس ثالث فقط در چارچوب حقوق و شرایط معتبر.
6. **ویندوز:** runtime امضاشده/محافظت‌شده، lifecycle broker و Wintun، پاکسازی مسیر و DNS، ارتقای بی‌حذف و شکست بسته؛ Preview تا اعتبار امضای ویندوز.
7. **انتشار:** بتای اندروید مستقل پس از تست CI و ارتقای واقعی Full/Lite؛ هیچ نسخهٔ پایدار بدون تأیید رگرسیون و rollback. هزینهٔ جدید یا سرویس پولی لازم نیست.

این سند و script نقطهٔ آغاز فنی هستند، نه ادعای parity کامل.

## مسیر آزمون واقعی محلی و قرارداد Android

آزمون جداگانهٔ `scripts/hiddify_640_loopback.py` از همان باینری رسمی SHA-256 ثبت‌شده، برای VLESS/Trojan/Hysteria2/TUIC/AnyTLS پنج جفت سرویس/کلاینت فقط روی 127.0.0.1 می‌سازد. TLS گواهی موقت و مورد اعتماد همان کلاینت دارد، هیچ مسیر پشتیبان مستقیم در کلاینت و هیچ TUN، سرویس VPN یا دسترسی بیرونی وجود ندارد. پاسخ دقیق origin و رد گذرواژه/شناسه اشتباه باید در runner واقعی اثبات شوند. هر ۱۵ پیکربندی با `scheck` باینری پین‌شده پذیرفته شد؛ اجرای محلی سرویس به دلیل منع netlink در محیط توسعه ناموفق بود، نه اثبات خطای پروتکل. آزمون GitHub خواندنی جداگانه برای اجرای بدون sudo آماده است. این هنوز اتصال Android یا Windows نیست.

بررسی سورس دقیق `platform/ffi/platform.go` و `platform/ffi/core.go` (commit 6eb98df): رابط بومی `SetupWithPlatform` سپس `Start(configPath, configContent)`، `CancelStart`، `Stop` و `Close(mode)` دارد. `OpenTun` و `AutoDetectInterfaceControl(fd)` باید در Android به همان مالک VpnService با حفاظت سوکت و مالکیت روشن fd متصل شوند؛ تنظیم DNS و همه مسیرهای IPv4/IPv6، استثناها، MTU و بسته‌های مجاز/ممنوع از TunOptions نگاشت می‌شوند. اعلان شبکه تنها از طریق InterfaceUpdateListener و lifecycle همان سرویس. مطابق قرارداد سورس، ConnectionListener **نباید** داخل callback عملیات هسته را فراخوانی کند (Stop منتظر callback می‌ماند)؛ callback باید رویداد غیرمسدودکننده به state machine منتقل کند. Shell/Bridge/AutoRedirect اختیاری در Android فعال نمی‌شوند؛ خطاها fail-closed، هیچ مجوز یا قابلیت جدیدی بدون نیاز واقعی افزوده نمی‌شود. موتور فعلی Xray و انتخاب دقیق پروفایل باقی می‌ماند، تا آزمون Android این هسته در محصول فعال نخواهد شد.
