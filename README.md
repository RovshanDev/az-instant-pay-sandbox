# az-instant-pay-sandbox

[![CI](https://github.com/RovshanDev/az-instant-pay-sandbox/actions/workflows/ci.yml/badge.svg)](https://github.com/RovshanDev/az-instant-pay-sandbox/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

Ani ödənişlər sisteminin (AniPay tipli) öyrədici modeli: alias ilə ödəniş, idempotency, webhook və bankarası settlement. Spring Boot 4 + PostgreSQL.

*Educational sandbox of an instant payment system (AniPay-style): aliases, idempotency, signed webhooks, settlement netting.*

> **Bu, real AniPay deyil.** Real Ani Ödənişlər Sisteminin iştirakçıları yalnız banklardır. Bu layihə onun **ideyalarını** öyrənmək və öz sistemini (kafe, onlayn mağaza) qoşmadan əvvəl sınamaq üçündür. Bütün bank adları, IBAN-lar və şəxslər uydurmadır.

## Problem

Onlayn mağaza AniPay ilə ödəniş qəbul etmək istəyir, amma real sistemə birbaşa qoşula bilmir. Bu halda inteqrasiyanın ən çətin hissələrini harada sınamaq olar?
- Şəbəkə kəsiləndə ödəniş təkrar göndərilsə, pul iki dəfə çıxmamalıdır.
- Ödənişin nəticəsi gec gəlir (webhook) və bəzən çatmır.
- Gün sonunda bankın hesabı ilə öz sifarişlərini tutuşdurmaq lazımdır.

## Həll

```mermaid
sequenceDiagram
    participant Shop as Mağaza (az-merchant-pay)
    participant IPS as Sandbox
    participant Payer as Ödəyicinin bankı
    Shop->>IPS: POST /payment-requests (Idempotency-Key)
    IPS-->>Shop: 201 PENDING
    Payer->>IPS: approve (sandbox düyməsi)
    IPS->>IPS: limit, balans, pul hərəkəti, outbox
    IPS-->>Shop: webhook payment.completed (HMAC imza)
    Note over IPS: 09:30, 13:00, 15:00, 16:20: settlement sessiyası (netting)
```

| Mövzu | Necə |
|---|---|
| **Alias** | `PHONE` (+994XXXXXXXXX), `EMAIL`, `FIN`, `VOEN`. Yoxlama zamanı ad maskalanır: "Aysel M.", IBAN göstərilmir |
| **Idempotency** | Pul hərəkəti yaradan hər POST `Idempotency-Key` tələb edir. Eyni açar + eyni body → ilk cavab təkrarlanır (`Idempotent-Replayed: true`). Eyni açar + başqa body → 422. Eyni anda 10 eyni sorğu → 1 ödəniş (test var) |
| **Ödəniş növləri** | `TRANSFER` (ödəyici göndərir), `REQUEST` (biznes istəyir, ödəyici təsdiqləyir), `QR` (AZQR kodu [`az-qr`](https://github.com/RovshanDev/az-qr) ilə oxunur) |
| **Rədd səbəbləri** | `INSUFFICIENT_FUNDS`, `AMOUNT_LIMIT_EXCEEDED` (40 000 AZN), `DEBIT_LIMIT_EXCEEDED`, `PAYER_DECLINED`, `EXPIRED`, `QR_EXPIRED`, `BANK_UNAVAILABLE`. Rədd xəta deyil: ödəniş `REJECTED` statusu ilə yaranır |
| **Balans** | `UPDATE ... SET balance = balance - x WHERE balance >= x`: yoxlama və dəyişiklik bir SQL-dir. Hesablar həmişə eyni sırada kilidlənir (deadlock olmur) |
| **Debit limiti** | Bank sessiyalar arasında digər banklara "borcla" ödəyir. Xalis mövqe −limit-dən aşağı düşə bilməz |
| **Webhook** | Transactional outbox: webhook ödənişlə eyni tranzaksiyada yazılır, sonra göndərilir. `X-Signature: sha256=HMAC(secret, body)`, `X-Webhook-Id`. Uğursuz olanda 2, 4, 8, 16 s gözləyib yenidən cəhd edir, 5 cəhddən sonra `FAILED`. `FOR UPDATE SKIP LOCKED`: iki nüsxə eyni webhook-u göndərmir |
| **Settlement** | Multilateral netting: hər bank üçün bir rəqəm, cəmi həmişə 0. İş günlərində Bakı vaxtı ilə 4 sessiya: 09:30, 13:00, 15:00, 16:20 |
| **Test ssenariləri** | Məbləğ `13.13` → `BANK_UNAVAILABLE`, `7.77` → 3 s gecikmə (`application.yml`-də dəyişmək olar) |

## İşə salmaq

```bash
docker compose up -d          # PostgreSQL, port 5433
./mvnw spring-boot:run        # http://localhost:8081
./mvnw verify                 # 27 test (Testcontainers)
```

**Bank tətbiqi səhifəsi:** http://localhost:8081/bank.html ödəyicinin telefonunu əvəz edir: gələn sorğunu təsdiqləyin və ya QR kodun mətnini ödəyin. API açarını istəyir.

Docker: `./mvnw package && docker build -t az-instant-pay-sandbox:local .` Sağlamlıq və metrikalar ayrı portdadır (8091): `/actuator/health/readiness`, `/actuator/prometheus`.

Hər sorğuda `X-Api-Key: demo-key` olmalıdır (`SANDBOX_API_KEY` ilə dəyişmək olar).

Demo məlumatlar (`V2__demo_data.sql`):

| Sahib | Bank | Alias | Balans |
|---|---|---|---|
| Aysel Məmmədova | ALFA | PHONE +994551112233, EMAIL aysel@example.az | 500 |
| Rəşad Həsənov | BETA | PHONE +994702223344 | 50 |
| Nigar Əliyeva | DELT | FIN 5ABC123 | 1000 |
| Kafe Ləzzət MMC | GAMA | VOEN 1234567891, AZQR merchant id 123456789 | 0 |

## API

| Metod | Yol | Nə edir |
|---|---|---|
| GET | `/api/v1/aliases/{type}/{value}` | Alias-ı yoxla (maskalanmış ad, bank) |
| POST | `/api/v1/payments` | Köçürmə (Idempotency-Key) |
| POST | `/api/v1/payment-requests` | Ödəniş sorğusu (Idempotency-Key) |
| GET | `/api/v1/payments/{id}`, `/api/v1/payments/{id}/webhooks` | Status, webhook tarixçəsi |
| GET | `/api/v1/accounts/{iban}`, `/api/v1/accounts/{iban}/transactions?from&to` | Hesab, çıxarış (üzləşdirmə üçün) |
| GET | `/api/v1/settlement-sessions?date`, `/api/v1/settlement-sessions/{id}` | Sessiyalar və bankların mövqeləri |
| GET | `/api/v1/sandbox/payers/{type}/{value}` | Ödəyicinin ekranı: balans və gözləyən sorğular |
| POST | `/api/v1/sandbox/payment-requests/{id}/approve` \| `/decline` | Ödəyicinin bank tətbiqindəki düymə |
| POST | `/api/v1/sandbox/qr-payments` | Ödəyici AZQR kodunu oxudub ödəyir (Idempotency-Key) |
| POST | `/api/v1/sandbox/accounts` | Test hesabı yarat |
| PUT | `/api/v1/sandbox/accounts/{iban}/notification` | Webhook URL-i qeyd et, imza açarını al |
| POST | `/api/v1/sandbox/settlement-sessions` | Sessiyanı indi işə sal |

Nümunə:

```bash
curl -X POST localhost:8081/api/v1/payments -H 'X-Api-Key: demo-key' -H 'Idempotency-Key: 7f9c' \
  -H 'Content-Type: application/json' -d '{
  "debtorIban": "AZ00ALFA00000000000000000001",
  "creditor": {"aliasType": "VOEN", "aliasValue": "1234567891"},
  "amount": 12.40, "reference": "ORD-1042"}'
```

Webhook imzasını yoxlamaq (Java):

```java
Mac mac = Mac.getInstance("HmacSHA256");
mac.init(new SecretKeySpec(secret.getBytes(UTF_8), "HmacSHA256"));
String expected = "sha256=" + HexFormat.of().formatHex(mac.doFinal(rawBody.getBytes(UTF_8)));
boolean ok = MessageDigest.isEqual(expected.getBytes(UTF_8), header.getBytes(UTF_8));
```

## Mənbələr

- Sessiya vaxtları və bir ödənişin 40 000 AZN limiti: Mərkəzi Bank, [AÖS vasitəsilə əməliyyatların aparılması reqlamenti](https://uploads.cbar.az/assets/IPS_reglament.pdf) (Əlavə 4).
- AZQR: Mərkəzi Bank, [AZQR koda dair tələblər](https://uploads.cbar.az/assets/95c2381e5afe293429f981933.pdf) (12.11.2025).

## Məhdudiyyətlər

- Real sistemin mesaj formatı (ISO 20022), mTLS və bank imzaları modelləşdirilməyib: autentifikasiya sadə API açarıdır.
- Bayram günləri nəzərə alınmır: sessiyalar bazar ertəsi–cümə hər gün işləyir.
- Settlement yalnız hesablanır: Mərkəzi Bankdakı müxbir hesablar modelləşdirilməyib, bankların debit limiti sabitdir.
- Geri qaytarma (return) və sorğu üzrə qismən ödəniş yoxdur.
- Webhook URL-i yoxlanmır, sandbox istənilən ünvana sorğu göndərə bilər: açarı ictimai etməyin.
- Bütün test hesablarına bir API açarı ilə müraciət etmək olar: bu, sandbox üçündür, real sistem üçün yox.

## Lisenziya

[MIT](LICENSE)
