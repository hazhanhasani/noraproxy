# راهنمای توسعهٔ نوراپروکسی

[بازگشت به معرفی و دانلود](../README.md)

نسخهٔ اندروید نورا از کد [پیش‌انتشار v2rayNG 2.4.6](https://github.com/2dust/v2rayNG/commit/acffdd53f168905607303ba848f05f56648f1307) استفاده می‌کند. این نسخه امکانات مسیریابی و انتخاب برنامه‌ها را در Android TV گسترش می‌دهد. موتور Xray و سرویس VPN بومی حفظ شدن و نوراپروکسی رابط، امکانات و بسته‌بندی خودش رو اضافه می‌کنه. شناسهٔ برنامه: `app.noraproxy`.

| مسیر | کاربرد |
| --- | --- |
| [`native-vpn/`](../native-vpn/) | رابط Compose، امکانات نوراپروکسی و آزمون‌های اندروید |
| [`scripts/prepare_native_vpn.py`](../scripts/prepare_native_vpn.py) | اعمال تغییرات نوراپروکسی روی نسخهٔ ثابت‌شدهٔ v2rayNG |
| [جریان ساخت اندروید](../.github/workflows/native-vpn.yml) | آماده‌سازی وابستگی‌ها، ساخت، آزمون و بررسی امضای نسخهٔ رسمی |
| [ممیزی کامل قابلیت‌های v2rayNG](V2RAYNG-FEATURE-AUDIT.md) · [ممیزی Hiddify و نقشه انتقال](HIDDIFY-FEATURE-AUDIT.fa.md) · [ماتریس برابری و QA](UPSTREAM-ANDROID-PARITY.md) · [آزمون اتصال](CONNECTION-UI-QA.md) | فهرست پروتکل‌ها، تنظیمات، یکپارچه‌سازی Android و آزمون‌های پذیرش |
| [`site/`](../site/) · [راه‌اندازی وب‌سایت](../site/README.md) | منبع وب‌سایت و انتشار مستقل از APK |
| [`app/`](../app/) | نمونهٔ قدیمی انتخابگر؛ منبع APK رسمی نوراپروکسی نیست |

برای ساخت، از [جریان رسمی GitHub Actions](../.github/workflows/native-vpn.yml) شروع کن. این جریان نسخهٔ ثابت‌شدهٔ v2rayNG و وابستگی‌های بومی رو آماده می‌کنه. بعد از آماده‌سازی، فرمان ساخت محلی Debug اینه:

<div dir="ltr">

```bash
cd upstream/V2rayNG
./gradlew --no-daemon :app:assemblePlaystoreDebug
```
