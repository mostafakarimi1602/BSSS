# راهنمای کامل سرور کیف پول سکه و اشتراک ماهانه برنامه‌ساز (فاز ۱۰.۲.۱ — Cloudflare Workers + D1)

این سرویس بک‌اند جایگزین مدل قبلی VIP دائمی خود **برنامه‌ساز (`com.barnamehsaz.app`)** شده و سیستم‌های زیر را با **Cloudflare Workers + D1** مدیریت می‌کند:

1. **حساب کاربری ناشناس خودکار** (بدون ایمیل، شماره تماس، رمز عبور یا شناسه سخت‌افزاری) با **۳ سکه هدیه اولیه**.
2. **کد بازیابی با آنتروپی بالا (`BSZ-XXXX-XXXX-XXXX-XXXX-XXXX`)** که فقط **یک بار** هنگام ایجاد حساب نمایش داده می‌شود و در D1 تنها به‌صورت هش نمک‌دار **PBKDF2-HMAC-SHA256 (۱۰۰,۰۰۰ تکرار)** + هش شاخص‌دار (`recovery_lookup_hash`) ذخیره می‌شود.
3. **کیف پول سکه و دفترکل تراکنش (`coin_ledger`)** کاملاً سمت سرور و اتمیک از طریق **Cloudflare D1 `db.batch()`**.
4. **بسته‌های سکه مصرفی مایکت (`inapp`):** `BUY_COINS5`، `BUY_COINS9`، `BUY_COINS12`، `BUY_COINS16`.
5. **اشتراک ماهانه ساخت نامحدود (`BUY_MONTH`):**
   - خرید دستی ۳۰ روزه بر اساس ساعت UTC سرور، **فقط با `item_type = "inapp"`** (مقدار `"subs"` در سرور و اندروید رد می‌شود).
   - **بدون تمدید خودکار (No Auto-Renewal)**.
   - **سیاست انباشت (Stacking Policy — `EXTEND_FROM_ACTIVE_END`):** اگر کاربر دارای اشتراک فعال باشد و یک **تراکنش جدید و معتبر** `BUY_MONTH` انجام دهد، ۳۰ روز UTC به انتهای دوره فعلی (`current_period_end`) اضافه می‌شود و `current_period_start` حفظ می‌شود. اگر اشتراک منقضی یا نداشته باشد، دوره جدید از زمان سرور (`now`) تا `now + 30 days` شروع می‌شود. تکرار یا بازیابی همان تراکنش قبلی کاملاً idempotent است و هرگز مدت اشتراک را افزایش نمی‌دهد.
6. **سیستم رزرو اتمیک ساخت APK (الگوی Wallet-First در فاز ۱۰.۲.۱):** کسر موقت ۱ سکه هنگام شروع، نهایی‌سازی در موفقیت و بازگشت خودکار دقیقاً یک‌باره سکه در خطا، لغو یا انقضا (TTL: ۱۵ دقیقه). در `cancel`، `expire` و `complete` ابتدا ردیف کیف پول با شرط `reserved_balance >= 1` و `EXISTS(...)` به‌روزرسانی می‌شود، سپس ردیف `BUILD_REFUND` با کلید یکتای `refund:{reservation_id}` درج می‌شود و تنها در صورت وجود آن، وضعیت رزرو تغییر می‌کند.
7. **بازیابی امن خریدهای معلق با چالش منقضی‌شده (`POST /v1/billing/challenge/recovery`):** اگر خرید پرداخت‌شده مایکت به‌دلیل قطعی اینترنت تا انقضای چالش اولیه در صف رمزنگاری‌شده بماند، سرور پس از احراز هویت، تأیید امضای RSA، تأیید API رسمی شریک مایکت و اثبات مالکیت چالش اولیه در `wallet_challenges`، یک چالش جدید یک‌بارمصرف متصل به `bound_purchase_token_hash` صادر می‌کند.
8. **صف ماندگار نهایی‌سازی ساخت در اندروید:** نتایج ساخت (`COMPLETE`/`CANCEL`) با کلید idempotency قطعی پیش از ارسال به سرور در DataStore رمزنگاری‌شده ذخیره می‌شوند تا پس از بسته‌شدن برنامه یا راه‌اندازی مجدد دستگاه به‌صورت امن دوباره تلاش شوند. فایل APK ساخته‌شده در صورت خطای شبکه هرگز حذف نمی‌شود.

> **تفکیک مهم:** محصول **`BUY_VIP`** که کاربران برنامه‌ساز داخل **اپ‌های ساخته‌شده توسط خودشان** استفاده می‌کنند کاملاً مستقل است و توسط این سرویس به‌عنوان سکه یا اشتراک پذیرفته نمی‌شود.

> **API رسمی مستندشده مایکت:**
> - `POST https://developer.myket.ir/api/partners/applications/{PACKAGE_NAME}/purchases/products/{SKU_ID}/verify`
> - هدر: `X-Access-Token: {MYKET_ACCESS_TOKEN}` و بدنه: `{"tokenId": "{PURCHASE_TOKEN}"}`
> - هیچ Endpoint غیررسمی برای اشتراک خودکار (`subs`) یا Webhook بازگشت وجه فرض نشده است.
> - **اجبار تأیید سرور در Production:** زمانی که `ENVIRONMENT = "production"` باشد، مقدار `MYKET_REQUIRE_API_VERIFY` **باید** `"true"` و مقدار `MYKET_ACCESS_TOKEN` **باید** یک Secret معتبر و غیر-placeholder باشد؛ در غیر این صورت Worker با `503 SERVER_MISCONFIGURED` fail-closed می‌شود و هرگز به RSA-only تنزل پیدا نمی‌کند.

---

## ۱. مهاجرت غیرمخرب پایگاه داده D1

- **`0001_initial_schema.sql`** (حفظ‌شده): جداول فاز ۱۰.
- **`0002_coin_wallet_and_subscriptions.sql`** (حفظ‌شده، غیرمخرب): جداول کیف پول، حساب ناشناس، اشتراک، رزرو ساخت و چالش.
- **`0003_phase1021_reliability.sql`** (جدید، سازگار با گذشته): افزودن ستون nullable `bound_purchase_token_hash` و ایندکس بازیابی روی `wallet_challenges` بدون تغییر یا حذف هیچ داده قبلی.

```bash
# محلی
npx wrangler d1 migrations apply DB --local

# محیط توسعه
npx wrangler d1 migrations apply DB --remote --env development

# محیط تولید
npx wrangler d1 migrations apply DB --remote --env production
```

---

## ۲. فهرست Endpointها

همه پاسخ‌ها دارای هدرهای `Cache-Control: no-store`, `X-Content-Type-Options: nosniff` و `Strict-Transport-Security` هستند و CORS باز (`*`) ندارند.

| متد و مسیر | احراز هویت | توضیح |
|---|---|---|
| `GET /v1/health` | خیر | وضعیت سلامت سرویس، نسخه `10.2.1` و وضعیت غیرمحرمانه `myket_s2s_required` |
| `POST /v1/account/anonymous` | خیر (Rate-limited) | ساخت حساب ناشناس + ۳ سکه + برگرداندن یک‌باره `recovery_code` |
| `POST /v1/account/recover` | خیر (Rate-limited شدید) | بازیابی با کد بازیابی، ابطال اتمیک تمام نشست‌های قبلی و صدور توکن جدید |
| `GET /v1/account/me` | Bearer | اطلاعات حساب، موجودی سکه و وضعیت اشتراک |
| `GET /v1/wallet` | Bearer | موجودی معتبر کیف پول، سکه رزروشده و وضعیت اشتراک |
| `GET /v1/wallet/transactions` | Bearer | تاریخچه صفحه‌بندی‌شده (`limit`, `offset`) محدود به خود کاربر |
| `POST /v1/billing/challenge` | **Bearer (اجباری)** | صدور nonce یک‌بارمصرف (`bsz_ch_*`) متصل به `user_id`، `product_id` مشخص و `package_name` |
| `POST /v1/billing/challenge/recovery` | **Bearer (اجباری)** | صدور چالش بازیابی متصل به `bound_purchase_token_hash` پس از تأیید RSA + Myket S2S + مالکیت چالش اولیه |
| `POST /v1/billing/verify` | Bearer | تأیید RSA + API شریک مایکت + چالش اجباری + ثبت اتمیک `db.batch()` |
| `POST /v1/billing/restore` | Bearer | همان پایپلاین امنیتی `/v1/billing/verify` برای رسیدها + بازیابی وضعیت حساب |
| `POST /v1/build/reserve` | Bearer | رزرو اتمیک ۱ سکه (با قید `CHECK coin_balance >= 0`) یا مجوز ۰ سکه با اشتراک فعال |
| `POST /v1/build/complete` | Bearer | نهایی‌سازی اتمیک wallet-first رزرو ساخت موفق |
| `POST /v1/build/cancel` | Bearer | لغو اتمیک wallet-first رزرو و بازگشت دقیقاً یک‌باره سکه |
| `GET /v1/entitlement` | خیر | منسوخ‌شده (فاز ۱۰): همیشه `active: false` برمی‌گرداند |

---

## ۳. تنظیم Secretها و تفکیک محیط‌های Dev / Production

هیچ کلید خصوصی یا `MYKET_ACCESS_TOKEN` نباید داخل اپ اندروید یا مخزن Git قرار گیرد. پیش‌فرض top-level در `wrangler.toml` روی `MYKET_REQUIRE_API_VERIFY = "true"` قرار دارد. محیط `development` به‌صورت صریح `ENVIRONMENT = "development"` و `MYKET_REQUIRE_API_VERIFY = "false"` دارد و محیط `production` به‌صورت صریح `ENVIRONMENT = "production"` و `MYKET_REQUIRE_API_VERIFY = "true"` دارد.

Secretهای الزامی Production در Cloudflare:
- `MYKET_PUBLIC_KEY` (کلید عمومی RSA مایکت)
- `MYKET_ACCESS_TOKEN` (**الزامی در Production** — هدر `X-Access-Token` برای API رسمی شریک مایکت)
- `RECOVERY_PEPPER` (رشته تصادفی ۳۲+ بایتی برای HMAC بازیابی حساب)
- `ENTITLEMENT_SIGNING_PRIVATE_KEY` (کلید خصوصی ECDSA P-256 برای امضای مجوز ساخت)

```bash
cd cloudflare-worker
npx wrangler login
npx wrangler secret put MYKET_PUBLIC_KEY --env production
npx wrangler secret put MYKET_ACCESS_TOKEN --env production
npx wrangler secret put RECOVERY_PEPPER --env production
npx wrangler secret put ENTITLEMENT_SIGNING_PRIVATE_KEY --env production

npx wrangler d1 migrations apply DB --remote --env production
npx wrangler deploy --env production
```

## ۴. اجرای تست‌های خودکار Worker

تست‌های فاز ۱۰.۲.۱ روی SQLite واقعی درون‌حافظه‌ای با اجرای کامل فایل‌های Migration (`0001`، `0002` و `0003`) اجرا می‌شوند:

```bash
cd cloudflare-worker
npm test
npm run typecheck
```
