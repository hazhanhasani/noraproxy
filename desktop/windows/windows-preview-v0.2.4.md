## ویندوز ۱۰ و ۱۱، معماری x64

**هر دو نصاب آزمایشی‌اند و امضای دیجیتال ناشر ندارند.** ویندوز ممکن است هشدار ناشر ناشناس نشان دهد. حفاظت ویندوز را روشن نگه دارید. اگر دربارهٔ اصالت فایل تردید دارید، آن را اجرا نکنید.

**فقط یکی از این دو نصاب را انتخاب کنید.**

- **اگر ۰٫۲٫۱ دارید** در تنظیمات برنامه «بررسی به‌روزرسانی» را بزنید. پس از دانلود و بررسی هش، اتصال را قطع کنید و «نصب نسخهٔ دانلودشده» را بزنید. برای ارتقای دستی از `NoraProxy-Setup-0.2.4-win-x64.exe` استفاده کنید. این فایل برنامه را در مسیر قبلی به‌روزرسانی می‌کند. برای استفاده از Xray و SSH، در پاسخ به «Install the Xray and SSH tunnel runtime?» گزینهٔ **Yes** را انتخاب کنید و نصب جداگانهٔ موتور را با دسترسی مدیر به پایان برسانید. اگر No را بزنید فقط برنامهٔ دسکتاپ نصب می‌شود. برای افزودن موتور بعداً می‌توانید همین نصاب را دوباره اجرا کنید.
- **برای نصب تازه یا جایگزینی نسخهٔ یکپارچهٔ ۰٫۲٫۳** از `NoraProxy-Xray-Setup-0.2.4-win-x64.exe` استفاده کنید. این بستهٔ یکپارچه برنامه و موتور را با دسترسی مدیر نصب می‌کند. برنامه را از منوی Start با نام **NoraProxy with Xray (Preview)** و با دسترسی عادی اجرا کنید.

اگر از قبل بستهٔ یکپارچه یا موتور جداگانه نصب کرده‌اید، برای جایگزینی آن ابتدا اتصال را قطع کنید، نورا را ببندید و فقط بستهٔ یکپارچه یا موتور قبلی را در تنظیمات ویندوز حذف کنید. پوشهٔ داده‌های کاربر را پاک نکنید.

در این نسخه، اگر فقط بستهٔ یکپارچه منتشر شود، کاربر نسخهٔ دسکتاپ هم لینک انتشار را می‌بیند. برنامه برای دریافت پیش‌نمایش‌های بدون امضا صفحهٔ گیت‌هاب را باز می‌کند.

برای دانلود دستی، در پوشهٔ دانلود فرمان زیر را با نام فایلی که گرفته‌اید اجرا کنید. نتیجه را با فایل `.sha256` هم‌نام مقایسه کنید. هش فایل هویت ناشر را تأیید نمی‌کند.

```powershell
Get-FileHash .\NoraProxy-Setup-0.2.4-win-x64.exe -Algorithm SHA256
```

**Unsigned Windows x64 pre-release.** Windows may show an unknown publisher warning. Choose one package. The desktop upgrade keeps the per-user path and offers a separate optional administrator install for Xray and SSH. The combined package is a fresh administrator install. Disconnect and remove any previous protected runtime or combined package before replacing it. Verify the matching SHA-256 file. Testing across physical networks and DNS leak testing remain outstanding.
