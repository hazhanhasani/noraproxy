# ممیزی Hiddify App و برنامهٔ انتقال قابلیت‌ها به NoraProxy

> این سند وضعیت زمان ممیزی را ثبت می‌کند. برای تغییرات نسخهٔ ۰٫۲٫۴۳ و محدودیت‌های باقی‌مانده [راهنمای نسخهٔ اندروید](ANDROID-043.fa.md) را ببینید.

**تاریخ بررسی:** ۷ دسامبر ۲۰۲۶  
**مراجع:** Hiddify App stable v5.9.15 و pre-release v6.0.0  
**دامنه:** کلاینت Hiddify؛ این سند دربارهٔ Hiddify Manager یا ساخت سرور نیست.

## خلاصهٔ اجرایی

Hiddify فقط یک رابط کاربری برای V2Ray نیست. معماری آن بر پایهٔ sing-box است و از چند خانواده پروتکل و فرمت اشتراک پشتیبانی می‌کند. NoraProxy فعلی بر پایهٔ v2rayNG و Xray/libv2ray ساخته شده و رابط Kotlin/Compose اختصاصی دارد.

بنابراین انتقال صحیح، کپی‌کردن اپ Hiddify یا اجرای هم‌زمان دو VPN نیست. Hiddify در مخزن خود علاوه بر Xray از fork اختصاصی hiddify-sing-box و patchهای پروتکلی استفاده می‌کند؛ صرفاً افزودن sing-box استاندارد تضمین‌کنندهٔ برابری با آن نیست. قابلیت‌ها باید در سه دسته تفکیک شوند:

1. قابلیت‌هایی که روی Xray و سرویس VPN فعلی Nora قابل پیاده‌سازی‌اند.
2. قابلیت‌هایی که به API، endpoint کنترل‌شده یا طراحی امنیتی جداگانه نیاز دارند.
3. پروتکل‌ها و قابلیت‌هایی که به موتور sing-box یا سازگاری پروتکلی جدید نیاز دارند.

موتور دوم نباید بدون طراحی lifecycle و مالکیت واحد TUN به برنامه اضافه شود؛ دو سرویس VPN موازی می‌توانند اتصال، DNS، مسیریابی و Always-on را مختل کنند.

## امکانات مهم Hiddify 5.9 و 6.0

| قابلیت Hiddify | وضعیت در Nora 0.2.40 | تصمیم انتقال |
|---|---|---|
| VLESS، VMess، Trojan، Shadowsocks | پشتیبانی بومی Xray | حفظ و آزمون رگرسیون |
| WireGuard، Hysteria2، MASQUE | در خط upstream فعلی وجود دارد | حفظ؛ بررسی جداگانهٔ هر transport |
| TUIC، SSH، AnyTLS، AmneziaWG، WARP، Mieru و VLESS Encryption | پشتیبانی کامل در Xray فعلی تأیید نشده | بررسی پروتکل به پروتکل؛ احتمال نیاز به hiddify-sing-box |
| پروفایل رایگان WARP/Psiphon | سرویس داخلی متناظر در Nora وجود ندارد | فقط پس از بررسی provider، پایداری، مجوز و حریم خصوصی |
| قواعد آمادهٔ ضدسانسور منطقه‌ای | Routing و GeoIP/GeoSite موجود است، اما مجموعه‌قواعد Hiddify نیست | ممیزی منبع، نسخه‌بندی و rollback |
| VPN/Proxy mode و LAN sharing | تنظیمات native upstream موجود است | آزمون واقعی root، LAN و OEM |
| Chrome trusted roots | رفتار trust store با Hiddify همسان‌سازی نشده | بررسی امنیت TLS پیش از هر تغییر |
| ۳۰ زبان | UI اختصاصی Nora فارسی است و صفحات native منابع ترجمه دارند | parity کامل چندزبانه هنوز وجود ندارد |
| SOCKS، HTTP، Reality، TLS و transportهای پیشرفته | پشتیبانی upstream | حفظ و آزمون واقعی |
| اشتراک V2Ray و مدیریت گروه‌ها | موجود | حفظ |
| sing-box و Clash/Clash Meta subscription | برابری کامل با Hiddify تأیید نشده | نیازمند parser/adapter و تست تبدیل |
| انتخاب Fastest | Smart Core نورا موجود است | هدف انتخاب مستقل اضافه شود |
| Most stable | تاریخچهٔ reliability و jitter در Nora موجود است | هدف انتخاب مستقل اضافه شود |
| Gaming و Streaming | هدف اختصاصی در UI فعلی وجود ندارد | اولویت‌بندی جیتر، افت و پینگ اضافه شود |
| First working | در UI فعلی وجود ندارد | اضافه شود |
| Spread / Load balancing | Policy Group بومی upstream دارای random، round-robin و least-load است | نزدیک‌ترین امکانات از همان موتور قابل استفاده‌اند؛ برابری دقیق با Spread هیدیفای هنوز تأیید نشده و این هدف در selector اضافه نشده است |
| Kill Switch | Android Always-on VPN پشتیبانی می‌شود؛ blocking tunnel اختصاصی Hiddify در Nora وجود ندارد | راهنمای فعال‌سازی Lockdown سیستم‌عامل اضافه شده؛ این معادل کامل blocking tunnel هیدیفای نیست |
| Home-screen widget | ویجت پایهٔ toggle در upstream موجود است | نمایش وضعیت، نام سرور فعال و آخرین ping اندازه‌گیری‌شده اضافه شده؛ دکمهٔ Hi و نمایش جداگانهٔ نوع پراکسی هنوز وجود ندارد |
| Quick Settings tile | در Nora برند شده است | حفظ |
| DNS/IPv6/WebRTC leak test | عیب‌یابی محلی Nora فقط وضعیت پیکربندی را گزارش می‌کند | لینک اجرای آزمون خارجی ipleak.net در مرورگر اضافه شده؛ آزمون داخلی Nora و بررسی torrent/browser fingerprint هنوز پیاده نشده است |
| Which services work | آزمون اختصاصی سرویس‌ها در Nora وجود ندارد | نیازمند probe از مسیر واقعی Xray؛ درخواست مستقیم اپ قابل قبول نیست |
| Encrypted/disguised configs | فرمت اختصاصی Hiddify در Nora پیاده نشده | فقط با مشخصات رمزنگاری و قالب قابل‌اتکا؛ بدون حدس یا دورزدن |
| Per-provider x-hwid | پیاده‌سازی اختیاری و خاموش به‌صورت پیش‌فرض؛ شناسهٔ تصادفی مستقل برای هر دامنه، با HMAC-SHA256 و امکان بازنشانی | حفظ opt-in، اولویت سرآیند دستی و آزمون سازگاری پنل‌ها |
| Juicity، ShadowQUIC، GooseRelay و vpn:// | Juicity، ShadowQUIC، GooseRelay و vpn:// مربوط به AmneziaVPN/3x-ui در Xray فعلی تأیید نشده‌اند | نیازمند ارزیابی hiddify-sing-box و adapter واحد VPN |
| فرم‌های افزودن/ویرایش پروفایل | فرم‌های native upstream برای چند پروتکل موجود است؛ schema و پوشش فرم‌ها با هیدیفای یکسان نیست | حفظ و ممیزی تک‌تک schemaها |
| تشخیص نیاز به به‌روزرسانی REALITY | در Nora ممیزی اختصاصی نشده | بررسی با نسخهٔ core و خطای handshake |
| مصرف کم باتری / Smart Keep Top | Nora پایش foreground دارد؛ سیاست پارک‌کردن سرورها متفاوت است | طراحی محدودیت سنجش و مصرف، بدون polling مخفی |
| چندسکویی Android/iOS/Desktop | Nora Android کامل‌تر است؛ Windows فعلاً VPN فعال ندارد | پروژهٔ مستقل برای موتور دسکتاپ/iOS/macOS/Linux |

## قابلیت‌های دیگر Hiddify که باید در نقشهٔ راه بمانند

- **پروفایل‌های رایگان WARP و Psiphon:** Hiddify این‌ها را به‌عنوان پروفایل داخلی عرضه می‌کند. Nora نباید endpoint یا سرویس ثالث را بدون قرارداد، پایداری، شرایط استفاده و بررسی حریم خصوصی hard-code کند.
- **قواعد ضدسانسور منطقه‌ای:** وجود Routing و GeoIP/GeoSite در Nora به‌معنی برابری با rule setهای آمادهٔ Hiddify برای ایران، چین یا روسیه نیست؛ باید منبع، نسخه‌بندی و rollback هر rule set بررسی شود.
- **VPN/Proxy mode و اشتراک‌گذاری اتصال:** گزینه‌های native upstream در Nora در دسترس‌اند، اما سازگاری LAN sharing، root و هر OEM باید روی گوشی واقعی آزمایش شود.
- **Device Info و x-hwid:** ارسال شناسهٔ اختیاری است و به‌صورت پیش‌فرض خاموش می‌ماند. یک secret تصادفی ۲۴ نویسه‌ای فقط روی دستگاه ذخیره می‌شود؛ HMAC-SHA256 دامنه، شناسهٔ ۳۲ رقمی hex مستقل برای هر میزبان می‌سازد. فقط روی HTTPS عمومی و هنگام به‌روزرسانی اشتراک ارسال می‌شود؛ IMEI و Android ID استفاده نمی‌شوند. سرآیند دستی کاربر اولویت دارد و بازنشانی شناسه‌ها در تنظیمات موجود است.
- **Chrome trusted roots:** رفتار trust store هستهٔ Hiddify با Nora ممیزی و همسان نشده؛ تغییر trust store بدون بررسی ریسک MITM و سازگاری گواهی‌ها انجام نمی‌شود.
- **۳۰ زبان و UI چندسکویی:** Nora فعلاً UI اختصاصی فارسی و پوستهٔ بومی upstream دارد؛ ترجمهٔ کامل و parity ویندوز/مک/لینوکس/iOS پروژهٔ جداگانه است.
- **REALITY handshake expiry/update notice:** در این شاخه اضافه نشده و نیازمند تحلیل نسخهٔ Xray و پیام‌های handshake است.

## تغییرات قابل‌پیاده‌سازی روی موتور فعلی

این موارد به افزودن موتور VPN دوم نیاز ندارند:

- انتخاب هدف‌محور مسیر: سریع‌ترین، پایدارترین، بازی، پخش ویدئو و اولین سرور سالم
- اولویت‌دهی با دادهٔ واقعی latency، jitter و packet loss؛ نه حدس بر اساس نام کشور
- راهنمای فعال‌سازی Android Lockdown از تنظیمات سیستم
- ویجت صفحهٔ اصلی با وضعیت اتصال و نام سرور فعال
- حفظ Policy Groupهای native برای load balancing
- حفظ اولویت انتخاب دستی و محدودیت کشور هنگام failover

## قابلیت‌هایی که هنوز نباید به‌صورت صوری ادعا شوند

### ۱. آزمون نشت

لینک ipleak.net در Nora فقط مرورگر را به یک سرویس خارجی می‌برد؛ کاربر با لمس دکمه تصمیم می‌گیرد IP خروجی و DNS قابل مشاهده را به آن سرویس نشان دهد. این قابلیت، صفحهٔ native و یکپارچهٔ Hiddify نیست. تشخیص وجود DNS یا IPv6 در تنظیمات سیستم، اثبات نشت یا عدم نشت نیست. آزمون واقعی باید درخواست را از مسیر تونل Xray عبور دهد، پاسخ DNS و egress را از endpoint معتبر بررسی کند و WebRTC را در محیط مرورگر آزمایش کند. درخواست HTTP مستقیم از خود اپ، وقتی package از VPN مستثنا است، نتیجهٔ گمراه‌کننده تولید می‌کند.

### ۲. آزمون دسترسی سرویس‌ها

برای نمایش «ChatGPT کار می‌کند» یا «YouTube کار می‌کند»، probe باید از outbound واقعی پروکسی عبور کند و نتیجهٔ HTTP، redirect، TLS و خطای منطقه‌ای را تفسیر کند. تست مستقیم از شبکهٔ فیزیکی قابل قبول نیست.

### ۳. پروتکل‌های اختصاصی Hiddify

Juicity، ShadowQUIC و GooseRelay را نمی‌توان صرفاً با افزودن نام آن‌ها به فهرست پروتکل‌ها پشتیبانی کرد. باید parser، مدل تنظیمات، native core، inbound/outbound، lifecycle، import/export و تست اتصال واقعی وجود داشته باشد. مسیر محتمل، ارزیابی sing-box به‌عنوان runtime جایگزین/قابل‌انتخاب است؛ نه اجرای دو VpnService مستقل.

### ۴. شناسهٔ دستگاه و پروفایل رمزگذاری‌شده

شناسهٔ provider باید تصادفی، پایدار و مستقل برای هر اشتراک باشد؛ هرگز IMEI، Android ID یا شناسهٔ سخت‌افزاری خام ارسال نشود. قالب رمزگذاری‌شده نیز باید با احراز اصالت، مدیریت کلید و مشخصات قابل‌ممیزی طراحی شود.

## پیاده‌سازی این شاخه

- [x] ایجاد سیاست هدف‌محور انتخاب سرور بر پایهٔ نتایج واقعی Xray
- [x] افزودن تنظیمات Fastest، Most stable، Gaming، Streaming و First working
- [x] افزودن راهنمای فعال‌سازی Android Always-on VPN و Lockdown
- [x] ارتقای ویجت به نمایش وضعیت، نام سرور فعال و آخرین ping
- [x] افزودن لینک اختیاری آزمون مرورگری ipleak.net با افشای روشن اینکه سرویس ثالث IP/DNS قابل مشاهده را دریافت می‌کند
- [x] افزودن x-hwid اختیاری و per-host با secret تصادفی، اولویت سرآیند دستی و امکان بازنشانی
- [x] خواندن حجم و اعتبار از پاسخ اصلی اشتراک، بدون درخواست مستقیم و جداگانه از فرایند اپ
- [ ] تست build و unit test در CI
- [ ] تست عملی Lockdown، ویجت و اتصال روی گوشی واقعی

## مراحل بعدی

1. **Network Safety:** آزمون فعال DNS/IPv4/IPv6/WebRTC با مسیر تونل و endpoint کنترل‌شده.
2. **Service Reachability:** سنجش سرویس‌های منتخب از outbound واقعی Xray.
3. **Subscription compatibility:** Clash/Clash Meta و شناسهٔ per-provider با حفظ privacy.
4. **Core expansion:** امکان‌سنجی sing-box برای پروتکل‌های فاقد پشتیبانی Xray.
5. **Platform expansion:** بررسی جداگانهٔ Android TV و موتور VPN دسکتاپ.

## معیار پذیرش

هیچ قابلیت شبکه‌ای صرفاً با ظاهر UI «تکمیل» تلقی نمی‌شود. تست باید شامل ساخت config، import/export، اتصال واقعی، ترافیک، DNS، IPv4/IPv6، قطع/وصل، process death، Always-on و ارتقای نسخه باشد. تغییرات نیز باید از همان Xray/VPN service فعلی استفاده کنند مگر اینکه پروژهٔ مستقل core با آزمون و rollback تعریف شده باشد.

## منابع رسمی

- Hiddify App: https://github.com/hiddify/hiddify-app
- Hiddify releases: https://github.com/hiddify/hiddify-app/releases
- Hiddify documentation: https://hiddify.com/docs/
- NoraProxy: https://github.com/hazhanhasani/noraproxy
