# ممیزی Hiddify App و برنامهٔ انتقال قابلیت‌ها به NoraProxy

**تاریخ بررسی:** ۷ دسامبر ۲۰۲۶  
**مراجع:** Hiddify App stable v5.9.15 و pre-release v6.0.0  
**دامنه:** کلاینت Hiddify؛ این سند دربارهٔ Hiddify Manager یا ساخت سرور نیست.

## خلاصهٔ اجرایی

Hiddify فقط یک رابط کاربری برای V2Ray نیست. معماری آن بر پایهٔ sing-box است و از چند خانواده پروتکل و فرمت اشتراک پشتیبانی می‌کند. NoraProxy فعلی بر پایهٔ v2rayNG و Xray/libv2ray ساخته شده و رابط Kotlin/Compose اختصاصی دارد.

بنابراین انتقال صحیح، کپی‌کردن اپ Hiddify یا اجرای هم‌زمان دو VPN نیست. قابلیت‌ها باید در سه دسته تفکیک شوند:

1. قابلیت‌هایی که روی Xray و سرویس VPN فعلی Nora قابل پیاده‌سازی‌اند.
2. قابلیت‌هایی که به API، endpoint کنترل‌شده یا طراحی امنیتی جداگانه نیاز دارند.
3. پروتکل‌ها و قابلیت‌هایی که به موتور sing-box یا سازگاری پروتکلی جدید نیاز دارند.

موتور دوم نباید بدون طراحی lifecycle و مالکیت واحد TUN به برنامه اضافه شود؛ دو سرویس VPN موازی می‌توانند اتصال، DNS، مسیریابی و Always-on را مختل کنند.

## امکانات مهم Hiddify 5.9 و 6.0

| قابلیت Hiddify | وضعیت در Nora 0.2.39 | تصمیم انتقال |
|---|---|---|
| VLESS، VMess، Trojan، Shadowsocks | پشتیبانی بومی Xray | حفظ و آزمون رگرسیون |
| WireGuard، Hysteria2، MASQUE | در خط upstream فعلی وجود دارد | حفظ؛ بررسی جداگانهٔ هر transport |
| SOCKS، HTTP، Reality، TLS و transportهای پیشرفته | پشتیبانی upstream | حفظ و آزمون واقعی |
| اشتراک V2Ray و مدیریت گروه‌ها | موجود | حفظ |
| sing-box و Clash/Clash Meta subscription | برابری کامل با Hiddify تأیید نشده | نیازمند parser/adapter و تست تبدیل |
| انتخاب Fastest | Smart Core نورا موجود است | هدف انتخاب مستقل اضافه شود |
| Most stable | تاریخچهٔ reliability و jitter در Nora موجود است | هدف انتخاب مستقل اضافه شود |
| Gaming و Streaming | هدف اختصاصی در UI فعلی وجود ندارد | اولویت‌بندی جیتر، افت و پینگ اضافه شود |
| First working | در UI فعلی وجود ندارد | اضافه شود |
| Spread / Load balancing | Policy Group بومی upstream دارای random، round-robin و least-load است | از همان موتور استفاده شود؛ با انتخاب یک سرور اشتباه گرفته نشود |
| Kill Switch | Android Always-on VPN پشتیبانی می‌شود؛ راهنمای فعال‌سازی Lockdown در Nora نبود | راهنمای امن تنظیم Always-on و Block connections without VPN |
| Home-screen widget | ویجت پایهٔ toggle در upstream موجود است | نمایش وضعیت و نام سرور فعال |
| Quick Settings tile | در Nora برند شده است | حفظ |
| DNS/IPv6/WebRTC leak test | عیب‌یابی محلی Nora فقط وضعیت پیکربندی را گزارش می‌کند | تست فعال نیازمند مسیر آزمایش از داخل تونل و endpoint معتبر است |
| Which services work | آزمون اختصاصی سرویس‌ها در Nora وجود ندارد | نیازمند probe از مسیر واقعی Xray؛ درخواست مستقیم اپ قابل قبول نیست |
| Encrypted/disguised configs | فرمت اختصاصی Hiddify در Nora پیاده نشده | فقط با مشخصات رمزنگاری و قالب قابل‌اتکا؛ بدون حدس یا دورزدن |
| Per-provider x-hwid | شناسهٔ اختصاصی هر provider در Nora تأیید نشده | شناسه تصادفی مستقل برای هر اشتراک، با کنترل حریم خصوصی |
| Juicity، ShadowQUIC، GooseRelay و vpn:// | پشتیبانی Xray فعلی تأیید نشده | نیازمند ارزیابی sing-box و adapter واحد VPN |
| فرم‌های افزودن/ویرایش پروفایل | فرم‌های native upstream موجود است | حفظ؛ توسعهٔ فقط در صورت شکاف واقعی |
| تشخیص نیاز به به‌روزرسانی REALITY | در Nora ممیزی اختصاصی نشده | بررسی با نسخهٔ core و خطای handshake |
| مصرف کم باتری / Smart Keep Top | Nora پایش foreground دارد؛ سیاست پارک‌کردن سرورها متفاوت است | طراحی محدودیت سنجش و مصرف، بدون polling مخفی |
| چندسکویی Android/iOS/Desktop | Nora Android کامل‌تر است؛ Windows فعلاً VPN فعال ندارد | پروژهٔ مستقل برای موتور دسکتاپ/iOS/macOS/Linux |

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

تشخیص وجود DNS یا IPv6 در تنظیمات سیستم، اثبات نشت یا عدم نشت نیست. آزمون واقعی باید درخواست را از مسیر تونل Xray عبور دهد، پاسخ DNS و egress را از endpoint معتبر بررسی کند و WebRTC را در محیط مرورگر آزمایش کند. درخواست HTTP مستقیم از خود اپ، وقتی package از VPN مستثنا است، نتیجهٔ گمراه‌کننده تولید می‌کند.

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
- [x] ارتقای ویجت به نمایش وضعیت و نام سرور فعال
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
