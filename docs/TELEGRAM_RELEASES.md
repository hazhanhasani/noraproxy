# ارسال نسخهٔ رسمی اندروید نورا به تلگرام

ساخت و امضای APK در `main` فقط فایل آزمایش را در بخش Artifacts ذخیره می‌کند.
در این حالت انتشار عمومی و ارسال به [کانال رسمی نورا](https://t.me/noraproxy) انجام نمی‌شود.

## انتشار نسخهٔ تازه

۱. [آزمون‌های گوشی واقعی](ANDROID-RELEASE-QA.md) از جمله اتصال و تغییر شبکه را کامل کن.
۲. در [Build NoraProxy Native VPN](https://github.com/hazhanhasani/noraproxy/actions/workflows/native-vpn.yml)
گزینهٔ Run workflow را روی `main` باز کن و پس از تأیید آزمایش گوشی، `publish_release` را فعال کن.
۳. مرحلهٔ `publish-release` پس از تأیید امضا، هش و آزمون ارتقای درجا، همان فایل‌های آزموده‌شده
در این اجرا را در GitHub Releases منتشر می‌کند. نسخهٔ موجود جایگزین نمی‌شود.
۴. مرحلهٔ `telegram` برای نسخهٔ جدید، فایل کامل و هش آن را از انتشار عمومی دریافت می‌کند
و پس از بررسی آن‌ها فایل نصب را با توضیحات فارسی می‌فرستد. لینک پیام در خلاصهٔ اجرا ثبت می‌شود.

## تنظیم یک‌بارهٔ کانال

۱. با @BotFather یک ربات بساز و آن را با مجوز Post Messages مدیر کانالت کن.
۲. از https://my.telegram.org/apps یک `api_id` و `api_hash` بساز.
۳. کانال مقصد به‌صورت ثابت `@noraproxy` (https://t.me/noraproxy) در GitHub Actions تعریف شده است.
۴. در https://github.com/hazhanhasani/noraproxy/settings/secrets/actions سه مقدار زیر را به‌عنوان Secret ثبت کن.

| Secret | مقدار |
| --- | --- |
| `NORA_TG_BOT_TOKEN` | توکن ربات صادرشده در BotFather |
| `NORA_TG_API_ID` | شناسه عددی API در my.telegram.org |
| `NORA_TG_API_HASH` | هش API در my.telegram.org |

توکن‌ها را هرگز در کد یا گفت‌وگو قرار نده.

## ارسال APK بزرگ

Bot API عمومی تلگرام برای فایل‌های ارسالی محدودیت حدود ۵۰ مگابایت دارد.
APK نورا پروکسی بزرگ‌تر از این است. بنابراین ارسال توسط ربات با پروتکل
MTProto و کتابخانه Telethon انجام می‌شود. فایل در حافظه موقت CI است
و نشست ربات روی گیت‌هاب ذخیره نمی‌شود.

## کپشن تغییرات اختصاصی

برای اینکه متن کانال واقعاً تغییرات همان نسخه را نشان دهد،
می‌توانی برای هر نسخه فایلی مانند `release-notes/v0.2.4.fa.txt` بسازی.
در هر خط یک تغییر واقعی و قابل فهم کاربر بنویس.
سازنده کپشن آن‌ها را در قالب عنوان برجسته، بخش تغییرات، ضمانت امضا و
لینک نسخه رسمی قرار می‌دهد و محدودیت ۱۰۲۴ کاراکتر کپشن فایل تلگرام را رعایت می‌کند.
اگر فایل اختصاصی وجود نداشته باشد، تغییرات شناخته‌شده از پیام کامیت‌ها
دسته‌بندی می‌شوند. ویژگی جدیدی بدون شاهد ادعا نمی‌شود.

## بررسی رسید و رفع خطا

- رسید `NoraProxy-X.Y.Z.telegram.json` در فایل‌های همان نسخه، تگ، هش فایل و شناسهٔ پیام را ثبت می‌کند. اجرای دوباره پس از اعتبارسنجی رسید، لینک همان پیام را نشان می‌دهد.
- اگر تنظیمات ربات ناقص باشد یا بررسی نسخه یا هش شکست بخورد، مرحلهٔ تلگرام خطا می‌دهد. نسخهٔ عمومی در گیت‌هاب باقی می‌ماند.
- پیش از تلاش برای ارسال، فایل موقت `NoraProxy-X.Y.Z.telegram.pending.json` ثبت می‌شود. اگر نتیجه نامعلوم باشد، این فایل جلوی ارسال دوباره را می‌گیرد. تا زمانی که وضعیت روشن نشده، آن را پاک نکن.
- اگر پیام به کانال رسید ولی ثبت رسید شکست خورد، رسید را از خروجی `telegram-receipt-…` همان اجرا بازیابی کن. پس از تطبیق تگ، هش و شناسه با پیام کانال، فقط رسید را به فایل‌های نسخه اضافه کن. فایل نصب را دوباره نفرست.
- اگر اطمینان داری هیچ پیامی ارسال نشده و اجرای دیگری فعال نیست، ابتدا علت خطا را رفع کن. در صورت وجود نشانگر موقتِ مربوط به آن تلاش، فقط همان نشانگر را بردار. سپس در [Publish NoraProxy APK to Telegram](https://github.com/hazhanhasani/noraproxy/actions/workflows/telegram-release.yml) روی `main` تگ نسخهٔ رسمی موجود مثل `v0.3.0` را وارد کن.

## نمایش درست تغییرات در تلگرام

هر تغییر در یک پاراگراف مستقل و با **یک خط خالی** از تغییر بعدی جدا
می‌شود. برای جلوگیری از به‌هم‌ریختگی متن فارسی و انگلیسی، هر پاراگراف
با نشانگر راست‌به‌چپ `U+200F` شروع می‌شود. تیتر تکراری نسخه از فایل
`release-notes/vX.Y.Z.fa.txt` به فهرست تغییرات وارد نمی‌شود و اندازه
کپشن قبل از انتشار با واحدهای UTF-16 (سقف ۱۰۲۴) کنترل می‌شود.
این اصلاح روی پست‌های آینده اعمال می‌شود و پیام‌های گذشته را تغییر نمی‌دهد.


### Physical OpenVPN and automatic delivery

The native workflow builds only unless `publish_release` is explicitly enabled on main. Mark `physical_openvpn_status` as `passed` only after the exact build imports a real profile, establishes a tunnel and passes traffic on a physical Android phone. A `failed` result blocks stable publication. If the exact build is still `unverified`, only an explicit owner selection of `approve_unverified_openvpn` permits stable publication, after the same CI signing and in-place upgrade gates. The release notes state that physical OpenVPN is unverified.

The automatic channel post is deferred for an unverified build. After physical OpenVPN passes, use the existing tag-specific recovery workflow if the official stable release hasn't already been posted. Never run recovery for a failed or still-unverified physical result.
