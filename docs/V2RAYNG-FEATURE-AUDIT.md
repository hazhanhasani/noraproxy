# ممیزی ذره‌بینی قابلیت‌های v2rayNG و پوشش آن‌ها در NoraProxy

> این سند وضعیت زمان ممیزی را ثبت می‌کند. برای تغییرات نسخهٔ ۰٫۲٫۴۳ و محدودیت‌های باقی‌مانده [راهنمای نسخهٔ اندروید](ANDROID-043.fa.md) را ببینید.

## مبنای ممیزی

- نسخهٔ انتشار: [v2rayNG 2.4.5](https://github.com/2dust/v2rayNG/releases/tag/2.4.5)، منتشرشده در ۵ دسامبر ۲۰۲۶ و با وضعیت Pre-release.
- سورس مبنا: [آخرین master در ۷ دسامبر ۲۰۲۶](https://github.com/2dust/v2rayNG/commit/37f3b51615675294e1f7e76a0f2a2fd53f9a53fb).
- این master شامل تغییرات قابلیت‌های بعد از تگ 2.4.5، تست‌های parser برای فرمت‌های کانفیگ و ارتقای AGP به 9.5.3 است. commitهای انتهایی عمدتاً تست و زنجیرهٔ ساخت را به‌روز می‌کنند و موتور یا سرویس VPN جداگانه‌ای اضافه نمی‌کنند.

## تغییرات مهم پس از تگ 2.4.5

این snapshot فقط محتوای تگ Beta نیست؛ commitهای بعدی شاخهٔ master را نیز دارد:

- دکمهٔ به‌روزرسانی تکی هر اشتراک و گزینه‌های پیشرفتهٔ «Update More»
- تازه‌سازی تب‌های گروه پس از اتمام به‌روزرسانی اشتراک
- تنظیم مستقل برای حذف کانفیگ‌های نامعتبر و مرتب‌سازی خودکار پس از تست
- اصلاح مسیر DNS در Root Mode، شامل DNAT پرس‌وجوهای علامت‌گذاری‌شده و fallback IPv6
- اجرای startup هستهٔ Root در خارج از main thread
- تکمیل مرحله‌ای UI اندروید TV برای اشتراک‌ها، ویرایشگر اشتراک و مدیریت Assetها
- نوسازی Gradle/AGP و pin کردن NDK برای build تکرارپذیر

موارد بالا در ممیزی پایین‌تر به‌ترتیب در بخش اشتراک‌ها، سنجش، Root و Android TV پوشش داده شده‌اند.
- مقصد: بستهٔ مستقل Android با شناسهٔ `app.noraproxy`، رابط اصلی Nora و موتور/سرویس بومی Xray.
- این سند ممیزی سورس و مسیر دسترسی است؛ «وجود در سورس» یا «Build سبز» به‌تنهایی تأیید عملکرد روی گوشی واقعی نیست.
- درخت اپ اندروید این snapshot شامل ۲۳۳ فایل Kotlin است. این بررسی، خانواده‌های قابلیت، entry pointها، تنظیمات و ماژول‌های مالک هر قابلیت را پوشش می‌دهد؛ ادعای audit امنیتی خط‌به‌خط برای تمام ۲۳۳ فایل نیست.

## جمع‌بندی معماری

Nora نباید یک VPN engine دوم یا یک دیتابیس موازی بسازد. سورس upstream در زمان Build داخل APK نورا کامپایل می‌شود؛ بنابراین مالکیت این بخش‌ها همچنان با کد اصلی v2rayNG است:

- Xray/libv2ray، سرویس Android VPN، حالت proxy-only و root
- مدل پروفایل، MMKV، واردکردن و تبدیل کانفیگ‌ها
- سازندهٔ outbound/config و parserهای پروتکل
- subscription updater، routing، DNS، per-app proxy و user assets
- Activityها، ViewModelها، shortcutها، widget، Tasker، Quick Settings و backup

لایهٔ Nora، صفحهٔ خانه، انتخاب کشور/سرور، گروه اشتراک، تشخیص خطا، تجربهٔ اتصال و برند را روی همان موتور قرار می‌دهد. صفحهٔ «مدیریت پیشرفتهٔ پروفایل‌ها» نیز MainScreen بومی upstream را با همان MainViewModel و همان handler اکشن‌ها نمایش می‌دهد؛ بنابراین قابلیت‌های فهرست پروفایل‌ها نباید دوباره از صفر پیاده‌سازی شوند.

## ۱. پروتکل‌ها و مدل پروفایل

| قابلیت | وضعیت در سورس upstream | مسیر دسترسی در Nora |
| --- | --- | --- |
| VMess و VLESS | parser، URI و فرم دستی | مدیریت پیشرفتهٔ پروفایل‌ها ← افزودن/ویرایش |
| Shadowsocks | SIP002 و فرمت قدیمی | مدیریت پیشرفتهٔ پروفایل‌ها |
| SOCKS و HTTP | parser و فرم دستی | مدیریت پیشرفتهٔ پروفایل‌ها |
| Trojan | parser و فرم دستی | مدیریت پیشرفتهٔ پروفایل‌ها |
| WireGuard | URI و فایل پیکربندی WireGuard | مدیریت پیشرفتهٔ پروفایل‌ها |
| Hysteria2 | URI، فرم دستی، obfuscation و port hopping | مدیریت پیشرفتهٔ پروفایل‌ها |
| Hysteria قدیمی | enum سازگاری در مدل و پشتیبانی outbound/transport در Core؛ parser مستقل URI در مسیر import فعلی تأیید نشد | در فهرست editorهای دستی و parserهای URI فعلی، Hysteria2 پشتیبانی می‌شود؛ Hysteria قدیمی را قابلیت import مستقل فرض نکنید |
| MASQUE و WARP | پشتیبانی پروتکل MASQUE و تنظیمات stream آن | مدیریت پیشرفتهٔ پروفایل‌ها |
| Custom config | ویرایش JSON کامل | ویرایش پروفایل سفارشی |
| Custom outbound JSON | واردکردن outbound سفارشی از JSON | ویرایشگر Custom Config |
| Policy group / Balancer | leastPing، leastLoad، random و roundRobin؛ امکان test outbounds و fallback | افزودن نوع Policy Group |
| Proxy chain | ساخت زنجیره از پروفایل‌ها | افزودن/ویرایش Proxy Chain |

**نکتهٔ سازگاری:** پشتیبانی parser، پشتیبانی فرم دستی و پشتیبانی Xray سه موضوع جدا هستند. در تست پذیرش باید هر سه جداگانه بررسی شوند؛ وجود یک URI parser به معنی وجود فرم دستی برای همان پروتکل نیست.

## ۲. انتقال، رمزنگاری و پارامترهای اتصال

### Transportهای موجود در مدل upstream

- TCP
- mKCP
- WebSocket
- HTTP Upgrade
- XHTTP
- HTTP و H2
- gRPC
- Hysteria
- MASQUE
- XDrive

### Stream security و فیلدهای پروفایل

- TLS و Reality
- SNI، ALPN و fingerprint/uTLS
- ECH config
- verify peer certificate by name
- pinned CA SHA-256 و certificate pin
- Reality public key، short ID، spiderX و پارامترهای تکمیلی Reality
- ML-DSA-65 verification field
- Flow و تنظیمات مخصوص پروتکل
- header، path، serviceName، authority و حالت XHTTP
- XDrive service، secrets و extra

### قابلیت‌های انتقال پیشرفته

- Mux و concurrency
- XUDP concurrency و سیاست QUIC
- Fragmentation با نوع بسته، طول، فاصله و max split
- Hysteria port hopping و فاصلهٔ سراسری آن
- XDrive transport
- MASQUE/WARP

**امنیت:** نسخهٔ 2.4.5 تغییر مربوط به حذف پارامتر قدیمی `allowInsecure` را در یادداشت انتشار دارد. نورا نباید برای سازگاری ظاهری، bypass ناامن اعتبارسنجی TLS را دوباره اضافه کند. گواهی pinning و تنظیمات امن جایگزین باید حفظ شوند.

## ۳. مدیریت پروفایل و عملیات گروهی

در صفحهٔ مدیریت بومی پروفایل‌ها این قابلیت‌ها وجود دارند:

- چند گروه/تب و انتخاب گروه فعال
- فهرست تک‌ستونه یا دو‌ستونه
- جست‌وجوی نام و فیلتر فهرست
- انتخاب پروفایل و نمایش پروتکل/توضیحات/نتیجهٔ سنجش
- drag-and-drop برای مرتب‌سازی دستی
- locate کردن پروفایل انتخاب‌شده
- ویرایش، حذف و اشتراک‌گذاری پروفایل
- اشتراک‌گذاری به‌صورت QR، Clipboard و full content
- افزودن دستی پروفایل و افزودن Policy Group یا Proxy Chain
- حذف همه، حذف تکراری‌ها و حذف نامعتبرها با تأیید
- مرتب‌سازی بر اساس نتیجهٔ سنجش و اسکرول به بالای فهرست
- تست پروفایل فعلی، تست گروه و تست واقعی همهٔ پروفایل‌ها
- لغو تست و ردکردن callbackهای دیررس
- به‌روزرسانی اشتراک‌ها، restart سرویس و خروج
- Export همهٔ پروفایل‌ها

این‌ها از طریق `NoraAdvancedProfiles` و MainScreen بومی در دسترس‌اند؛ UI سادهٔ کارت‌های لوکیشن جایگزین مدیریت کامل پروفایل نیست.

## ۴. واردکردن، تبدیل و اشتراک‌گذاری

- لینک‌های VMess، VLESS، Shadowsocks، SOCKS، HTTP، Trojan، WireGuard، Hysteria/Hysteria2 و MASQUE
- فرمت‌های share سازگار با v2rayN
- JSON کامل و custom outbound JSON
- فایل WireGuard
- QR دوربین
- QR از تصویر گالری
- Clipboard
- فایل متنی/JSON از Storage Access Framework
- واردکردن گروهی چند لینک
- export و share به QR، Clipboard و full content
- deep link نصب کانفیگ/اشتراک و Android share intent

Nora برای واردکردن اشتراک، مسیر اختصاصی خودش را دارد تا URL اشتراک به گروه درست هدایت شود. همهٔ ورودی‌ها باید خطای قابل‌فهم بدهند و نباید لینک خصوصی یا credential را در log یا گزارش خطا بنویسند.

## ۵. اشتراک‌ها و به‌روزرسانی

### مدیریت گروه

- افزودن، ویرایش، حذف، فعال/غیرفعال‌کردن و مرتب‌سازی گروه‌ها
- به‌روزرسانی یک گروه یا همهٔ گروه‌های انتخاب‌شده
- به‌روزرسانی بیشتر با انتخاب گروه‌ها
- به‌روزرسانی تکی هر اشتراک
- auto-update و فاصلهٔ زمانی؛ حداقل فاصلهٔ مجاز در upstream برابر ۱۵ دقیقه است
- User-Agent سفارشی
- Request Headers به‌صورت JSON
- فیلتر نام‌ها با Regular Expression
- انتخاب proxy ورودی و خروجی برای پروفایل‌های گروه
- گزینهٔ جداگانهٔ پذیرش URL اشتراک HTTP ناامن؛ این گزینه با bypass اعتبارسنجی TLS برای outbound یکی نیست و باید با هشدار امنیتی نمایش داده شود
- auto-test پس از update و گزینه‌های auto-remove invalid و auto-sort پس از تست
- نمایش زمان آخرین به‌روزرسانی
- دریافت usage/traffic/expiry از اطلاعاتی که provider ارسال می‌کند

### پوشش Nora

- تب اشتراک مستقل با افزودن لینک، Clipboard، QR دوربین، QR گالری و فایل
- مدیریت گروه‌ها و کانفیگ‌های هر گروه
- foreground refresh برای گروه‌های فعال و دارای URL
- ping گروه‌های فعال و کانفیگ‌های محلی
- نگه‌داشتن نتیجهٔ پینگ قبلی هنگام refresh و تطبیق GUID جدید فقط با پروفایل واقعاً یکسان
- نمایش حجم و زمان باقی‌مانده فقط در صورت دریافت دادهٔ معتبر

**مسیر تکمیلی:** ویرایشگر بومی اشتراک از بخش «مدیریت پیشرفته ← تنظیمات پیشرفته اشتراک‌ها» قابل دسترسی است؛ این مسیر برای User-Agent، Request Headers، فیلتر، auto-update، فاصلهٔ به‌روزرسانی و proxy ورودی/خروجی است. کارت سادهٔ اشتراک در Nora جایگزین این فیلدهای پیشرفته نیست.

## ۶. سنجش کیفیت، Observatory و Balancer

- TCP/URL delay test با آدرس قابل تنظیم
- Real Xray config test برای سنجش قابل‌استفاده‌بودن مسیر
- concurrency سنجش واقعی
- تست گروه و تست همهٔ گروه‌های فعال
- auto-remove invalid پس از تست
- auto-sort پس از تست
- Observatory برای leastPing
- burst Observatory برای leastLoad
- interval، method، sampling و timeout قابل تنظیم
- Policy Group با fallback و گزینهٔ test outbounds
- مرتب‌سازی خودکار بر اساس نتایج و حفظ وضعیت هنگام refresh

### تفاوت با Smart Engine نورا

Smart Engine نورا علاوه بر امکانات بومی، انتخاب کشور، علاقه‌مندی/اخیر، فیلتر کیفیت و failover را دارد. failover فعلی فقط بر اساس دو نتیجهٔ منفی مستقل از تست واقعی، وجود جایگزین موفق در کشور ترجیحی و cooldown پنج‌دقیقه‌ای انجام می‌شود؛ انتخاب دستی کاربر اولویت دارد. این سیستم **مانیتورینگ دائمی پس‌زمینه** نیست: تست‌ها با ورود به foreground پس از refresh و با درخواست صریح کاربر شروع می‌شوند.

## ۷. Routing، Rule Set و Per-App

### Routing

- ترتیب قوانین و فعال/غیرفعال‌کردن هر قانون
- Domain و IP rule
- انتخاب outboundهای proxy، direct و block
- Domain strategy
- presetهای آماده
- import/export از Clipboard
- import URL مربوط به Rule Set از QR و Clipboard
- قوانین مبتنی بر GeoIP و GeoSite
- مدیریت fallback و سیاست‌های routing

### User Assets

- فایل‌های GeoIP و GeoSite
- منابع پیش‌فرض و منابع جایگزین
- افزودن از URL یا فایل محلی
- به‌روزرسانی و حذف asset
- استفاده از asset در Rule Set

### Per-App Proxy

- انتخاب برنامه‌ها
- allowlist/bypass mode
- انتخاب همه، معکوس‌کردن انتخاب و انتخاب برنامه‌های proxy
- جست‌وجو، import/export انتخاب برنامه‌ها

این صفحات از Advanced Hub نورا باز می‌شوند و از همان تنظیمات native استفاده می‌کنند.

## ۸. DNS، IPv6 و VPN

- IPv6 و ترجیح IPv6
- Local DNS و Fake DNS
- VPN DNS
- Remote DNS و Domestic DNS
- DNS parallel query
- DNS serve stale
- DNS region validation
- DNS hosts
- outbound domain resolve method
- LAN bypass
- interface address و MTU
- HEV tunnel، log level و read/write timeout
- Android HTTP proxy integration
- local SOCKS inbound
- dynamic SOCKS port
- SOCKS username/password و UDP
- proxy sharing
- VPN mode و proxy-only mode
- root mode و root LAN/tethering sharing
- IPv4/IPv6 routing و DNS handling در root runtime

گزینه‌های وابسته به root، VPN mode یا نسخهٔ اندروید باید فقط در شرایط پشتیبانی‌شده فعال باشند. وجود toggle در UI به‌تنهایی اثبات عبور صحیح ترافیک نیست.

## ۹. یکپارچه‌سازی با Android

- Always-on VPN capability
- foreground service و notification
- Quick Settings tile
- home-screen/keyguard widget
- Dynamic Shortcuts: switch، scan، start و stop؛ targetPackage مستقل برای Play Store و F-Droid
- نام برنامه در source set مستقل F-Droid نیز NoraProxy می‌شود
- Boot receiver برای boot، locked boot و package replaced
- Tasker activity/receiver
- share intent و URL scheme برای import
- دوربین و فایل‌پیکر
- Android TV launcher و UI بومی upstream

در این نسخهٔ Nora، Quick Settings tile با آیکون و نام NoraProxy برند شده است. targetPackage چهار Shortcut در flavor فروشگاه به `app.noraproxy` و در flavor فدورا به `app.noraproxy.fdroid` تغییر می‌کند؛ نام برنامه در resource مستقل F-Droid نیز به NoraProxy بازنویسی می‌شود تا برچسب launcher و tile به نام upstream برنگردد. CI این موضوع را کنترل می‌کند.

**مرز پلتفرم:** UI موبایل Nora است؛ Android TV همچنان UI بومی upstream را به ارث می‌برد و ادعای طراحی مجدد کامل TV برای Nora نداریم.

## ۱۰. تنظیمات UI، نگهداری و پشتیبانی

- زبان، light/dark، dynamic color
- نمایش speed، تأیید حذف، دو‌ستونه و group-all display
- Logcat: مشاهده، فیلتر، پاک‌کردن، کپی و share
- Backup/Restore محلی
- WebDAV backup/restore
- پاک‌سازی storage پروفایل‌ها
- About، مجوزهای متن‌باز، مترجمان و Privacy Policy
- بررسی نسخه و pre-release در updater بومی upstream

برای انتشار Nora، مسیر update باید از updater امضاشدهٔ خود Nora استفاده کند؛ updater رسمی v2rayNG نباید جایگزین آن شود.

## ۱۱. قابلیت‌های اختصاصی Nora که از upstream فراتر می‌روند

### پیاده‌سازی‌شده در سورس NoraProxy 0.2.39

- رابط Home با کنترل اتصال یک‌مرحله‌ای و وضعیت اتصال مبتنی بر state واقعی سرویس
- تب Locations با جست‌وجو، پرچم کشور، علاقه‌مندی‌ها و اخیر
- انتخاب تطبیقی مسیر با امتیاز latency، median jitter و packet loss بر پایهٔ نتایج واقعی Xray
- تاریخچهٔ کیفیت جداگانه برای Wi-Fi، دیتای موبایل و Ethernet؛ با fallback تجمیعی
- ذخیرهٔ حداکثر ۱۲ نمونه برای هر مسیر؛ نگهداری تا ۷ روز و امتیازدهی از نمونه‌های ۲۴ ساعت اخیر
- اثرگذاری تدریجی تاریخچه پس از ۳ نمونه؛ اندازه‌گیری تازه همچنان می‌تواند سرور جدید را برنده کند
- active route monitoring هر ۳ دقیقه فقط هنگامی که Nora در foreground است و VPN متصل است
- Smart failover با آستانهٔ قابل تنظیم ۲ تا ۴ شکست، cooldown قابل تنظیم ۱ تا ۱۰ دقیقه، اولویت انتخاب دستی و محدودیت کشور انتخاب‌شده
- جلوگیری از failover بر اساس نتایج متعلق به شبکهٔ قبلی
- حفظ زمان جلسه در handoff خودکار
- تشخیص مرحلهٔ اتصال و timeout بدون نمایش اتصال کاذب
- تاریخچهٔ محلی اتصال/قطع، تغییر مسیر، failover و تغییر شبکه؛ با قابلیت پاک‌سازی
- هشدار درون‌برنامه‌ای مصرف ۸۰٪ و ۹۰٪، اعتبار سه روز آینده و اشتراک منقضی‌شده؛ فقط با دادهٔ معتبر provider
- گزارش عیب‌یابی شامل نوع شبکهٔ فیزیکی، Android validation، وجود DNS، IPv4/IPv6، default route و metered؛ بدون ذخیره یا نمایش IP، DNS address، SSID، GUID، URL یا کانفیگ
- گزارش خطای opt-in با حداقل داده و بدون URL/کانفیگ/credential
- updater امضاشدهٔ اختصاصی Nora، مشروط به انتشار APK با گواهی دائمی
- کاشی Quick Settings، چهار Dynamic Shortcut و کانال اعلان foreground با هویت NoraProxy

### مدل امتیازدهی مسیر

- Packet Loss از نسبت نمونه‌های ناموفق به کل نمونه‌های واقعی در پنجرهٔ امتیازدهی محاسبه می‌شود.
- Latency از median نمونه‌های موفق به‌دست می‌آید؛ یک مقدار لحظه‌ای به‌تنهایی معیار پایداری نیست.
- Jitter از median اختلاف مطلق latencyهای موفق و متوالی محاسبه می‌شود.
- وزن امتیاز: ۵۰٪ قابلیت اطمینان، ۳۵٪ latency و ۱۵٪ jitter؛ در نبود jitter وزن‌ها بازتوزیع می‌شوند.
- امتیاز تاریخچه با تعداد نمونه‌ها confidence می‌گیرد؛ نتیجهٔ منفی تازه، امتیاز تاریخی خوب را override می‌کند.
- کلیدهای تاریخچه SHA-256 از group/transport/profile ساخته می‌شوند؛ شناسهٔ خام پروفایل در preference ذخیره نمی‌شود.

این شاخص‌ها تخمین کیفیت مسیر بر اساس سنجش‌های واقعی Xray هستند؛ جایگزین اندازه‌گیری packet-level از طریق capture شبکه یا معیار مستقل handshake نیستند.

## ۱۲. شکاف‌ها و محدودیت‌های فعلی

- پایش فعال در نسخهٔ فعلی فقط هنگام باز بودن Nora و اتصال VPN اجرا می‌شود؛ سرویس پایش مخفی پس‌زمینه یا polling دائمی ایجاد نشده است.
- هشدار مصرف/انقضا درون‌برنامه‌ای است و زمانی قابل نمایش است که اطلاعات معتبر اشتراک از provider دریافت شده باشد؛ اعلان زمان‌بندی‌شدهٔ پس‌زمینه ادعا نمی‌شود.
- عیب‌یابی DNS فقط وجود تنظیم DNS را گزارش می‌کند؛ موفقیت resolve دامنه یا دسترسی به DNS server را مستقلاً آزمایش نمی‌کند.
- وضعیت IPv4/IPv6 نشان‌دهندهٔ وجود آدرس روی رابط شبکه است، نه تضمین دسترسی اینترنت از آن خانواده.
- ابزار Routing و Per-App بومی upstream در Advanced Hub در دسترس‌اند و Backup/Restore برای بازگشت وجود دارد؛ Nora هنوز preset اختصاصی با preview/diff و rollback خودکار اضافه نکرده است.
- Android TV همچنان رابط upstream دارد و بازطراحی اختصاصی Nora برای TV انجام نشده است.
- بعضی گزینه‌های UI بومی مثل speed و double-column فقط روی صفحهٔ مدیریت پروفایل بومی اثر دارند، نه لزوماً کارت‌های اختصاصی Nora.
- متن‌های hard-coded نورا هنوز به‌طور کامل با همهٔ زبان‌های upstream هماهنگ نشده‌اند.
- Build و unit test سبز، جایگزین تست واقعی گوشی، ترافیک، DNS، IPv6، Always-on، root، Tasker، widget، shortcut و Android TV نیست.
- APK آزمایشی Debug با گواهی انتشار متفاوت است و نمی‌تواند روی نسخهٔ Release نصب‌شده به‌روزرسانی درجا انجام دهد.
- انتشار عمومی 0.2.39 و OTA تا ثبت چهار secret امضای دائمی و تأیید گواهی ثابت انجام نمی‌شود.

## ۱۳. ماتریس پذیرش پیش از انتشار

| حوزه | تست الزامی |
| --- | --- |
| پروتکل‌ها | ساخت/ویرایش/اتصال VMess، VLESS Reality، SS، Trojan، SOCKS، HTTP، WireGuard، Hysteria2، MASQUE، Custom JSON |
| Transport | TCP، WS، gRPC، XHTTP، HTTP Upgrade، XDrive و TLS/Reality |
| Subscription | یک گروه، چند گروه، custom headers، user-agent، filter، pre/post proxy، per-group update و bulk update |
| Routing | proxy/direct/block، Rule Set، GeoIP/GeoSite و ترتیب قوانین |
| DNS | remote/domestic/local/fake DNS، IPv6، LAN bypass، MTU |
| VPN | VPN، proxy-only، HEV، root mode روی دستگاه rooted |
| Android | QS tile، چهار shortcut، widget، boot، Tasker، deep link، share intent، Always-on |
| نگهداری | backup محلی، WebDAV، restore خراب، logcat و About |
| Nora | انتخاب دستی، امتیاز تطبیقی latency/jitter/loss، پروفایل شبکه، پایش فعال foreground، failover قابل تنظیم، تاریخچهٔ محلی، هشدار سهمیه/انقضا و diagnostics شبکه |
| انتشار | upgrade با امضای قبلی، SHA-256، رد امضای نامعتبر، OTA و نسخهٔ release |

## تعریف تکمیل

- [x] سورس رسمی 2.4.5 و master پس از آن بررسی و pin شده است.
- [x] صفحهٔ پروفایل بومی و engine مشترک در معماری Nora حفظ شده‌اند.
- [x] دسترسی مستقیم به تنظیمات پیشرفتهٔ اشتراک و About در Advanced Hub اضافه شده است.
- [x] targetPackage میانبرهای Android برای Play Store (`app.noraproxy`) و F-Droid (`app.noraproxy.fdroid`) اصلاح و در CI کنترل شده است.
- [x] پیاده‌سازی کد امتیاز تطبیقی، تاریخچهٔ per-network، پایش foreground، failover قابل تنظیم، هشدار اشتراک و diagnostics خصوصی
- [x] افزودن unit test برای امتیازدهی، history، failover، هشدارها و diagnostics
- [ ] تست دستی تمام پروتکل‌ها و تنظیمات روی دستگاه واقعی
- [ ] تست Android TV، root، Tasker، widget، shortcut و Always-on VPN
- [ ] تست upgrade با گواهی انتشار اصلی و تأیید OTA
- [ ] پیاده‌سازی preview/diff و rollback اختصاصی برای presetهای Routing
