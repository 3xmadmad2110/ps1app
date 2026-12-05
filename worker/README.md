# سایت farsipsx روی Cloudflare Worker

این پوشه شامل سایت عمومی شبیه اپ + پنل ادمین کامل + API همگامسازی با پنل محلی است. بازیها بر اساس **پلتفرم** دستهبندی میشوند (پیشفرض: پلیاستیشن ۱) و کاربر میتواند در سایت بر اساس پلتفرم و ژانر فیلتر کند. لیست پلتفرمها و ژانرها از پنل ادمین قابل اضافه/حذف است.

## ساختار

- `src/index.js` — مسیرها، D1، احراز هویت و API
- `src/ui.js` — ظاهر سایت و پنل ادمین (بدون فایل استاتیک جداگانه)
- `src/auth.js` — کوکی نشست امضاشده با HMAC
- `migrations/0001_init.sql` — جدولهای `games`، `settings`، `sync_logs`، `admin_logs`
- `migrations/0002_platform.sql` — ستون `platform` برای دستهبندی پلتفرم (پیشفرض: پلیاستیشن ۱)
- `migrations/0003_platforms_setting.sql` — لیست پلتفرمهای قابل ویرایش توسط ادمین
- `migrations/0004_genres_setting.sql` — لیست ژانرهای قابل ویرایش توسط ادمین
- `migrations/0005_app_config.sql` — تنظیمات پویای اپ
- `migrations/0006_contact_ids.sql` — آیدی تلگرام و بله برای بخش ارتباط با ما
- `migrations/0007_alt_sources.sql` — لینک جایگزین دیتا/مانیفست برای هر بازی و لینک جایگزین بایوس
- `migrations/0008_name_fa.sql` — نام فارسی بازی برای نمایش زیر نام انگلیسی
- `wrangler.toml` — تنظیم Worker و D1

## استقرار

1. دیتابیس D1 بسازید:

```bash
wrangler d1 create ps1app-catalog
```

2. `database_id` خروجی را در `wrangler.toml` جایگزین `REPLACE_WITH_D1_DATABASE_ID` کنید.

3. مهاجرت را اعمال کنید:

```bash
wrangler d1 execute ps1app-catalog --file=worker/migrations/0001_init.sql
wrangler d1 execute ps1app-catalog --file=worker/migrations/0002_platform.sql
wrangler d1 execute ps1app-catalog --file=worker/migrations/0003_platforms_setting.sql
wrangler d1 execute ps1app-catalog --file=worker/migrations/0004_genres_setting.sql
wrangler d1 execute ps1app-catalog --file=worker/migrations/0005_app_config.sql
wrangler d1 execute ps1app-catalog --file=worker/migrations/0006_contact_ids.sql
wrangler d1 execute ps1app-catalog --file=worker/migrations/0007_alt_sources.sql
wrangler d1 execute ps1app-catalog --file=worker/migrations/0008_name_fa.sql
```

4. Secretها را تنظیم کنید:

```bash
wrangler secret put ADMIN_PASSWORD
wrangler secret put SESSION_SECRET
wrangler secret put SYNC_TOKEN
```

5. دامنهٔ اختصاصی را در داشبورد Cloudflare به Worker متصل کنید، یا قسمت `[[routes]]` در `wrangler.toml` را پر کنید.

6. استقرار:

```bash
wrangler deploy
```

آدرس `workers.dev` حاصل از deploy، **آدرس ثابت Bootstrap** است که باید در پنل محلی و موقع ساخت APK به اپ داده شود. حتی اگر دامنهٔ سایت عوض شود، این آدرس ثابت میماند و اپ هر بار آخرین آدرس سایت را از آن میخواند.

## مسیرها

| مسیر | توضیح |
|---|---|
| `/` | سایت عمومی؛ فقط کاور، توضیح، ویدیو آپارات و دکمهٔ کافه بازار |
| `/cover/:slug` | کاور را از لینک داخلی GitHub میخرد و با دامنهٔ سایت نمایش میدهد |
| `/api/bootstrap` | آخرین آدرس سایت/کافهبازار را به اپ میدهد |
| `/api/games` | لیست امن بازیها؛ بدون لینک APK/OBB/ریلیز |
| `/api/games/:slug` | جزئیات امن بازی بههمراه ویدیو |
| `/api/ingest` | دریافت متادیتا از پنل محلی (نیاز به `SYNC_TOKEN`) |
| `/api/settings` | بروزرسانی تنظیمات توسط پنل محلی (نیاز به `SYNC_TOKEN`) |
| `/api/admin-sso` | ساخت لینک ورود یک‌بارمصرف به پنل ادمین برای پنل محلی (نیاز به `SYNC_TOKEN`) |
| `/admin/sso` | ورود خودکار به پنل ادمین با توکن کوتاه‌عمر |
| `/admin` | پنل ادمین |
| `/admin/api/*` | CRUD بازیها، تنظیمات و لاگها |

## نکات امنیتی

- لینکهای `apk_url`، `obb_url`، `release_url` و `package_name` فقط در D1 و پنل ادمین وجود دارند و در API عمومی برگردانده نمیشوند.
- ویدیو آپارات در پنل ادمین یا هنگام Sync از پنل محلی وارد میشود و بهصورت Embed نمایش داده میشود.
- `SYNC_TOKEN` را در `.env` پنل محلی بهعنوان `SITE_SYNC_TOKEN` بگذارید.
- رمز ادمین و توکنها را در گیت کامیت نکنید.
