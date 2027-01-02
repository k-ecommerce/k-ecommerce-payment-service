# k-ecommerce-payment-service

Demo ödeme karar servisi. **Java 25 + Spring Boot 3.5.16** ile geliştirilmiştir; ödeme kararlarını ve event loglarını **PostgreSQL (`payment_db`)** üzerinde tutar, **Kafka** üzerinden `order.created` tüketip `payment.approved` / `payment.rejected` yayınlar.

Gerçek bir ödeme sağlayıcısına bağlanmaz. Karar, ortam değişkeniyle belirlenen demo moduna göre verilir.

## Karar mekanizması

| `PAYMENT_MODE` | Davranış | Yayınlanan event |
|---|---|---|
| `APPROVE` (varsayılan) | Gelen tüm yeni siparişleri onaylar | `payment.approved` |
| `REJECT` | Gelen tüm yeni siparişleri reddeder; sebep `PAYMENT_REJECT_REASON` değeridir | `payment.rejected` |

İlgili `application.yml` bölümü:

```yaml
payment:
  mode: ${PAYMENT_MODE:APPROVE}
  reject-reason: ${PAYMENT_REJECT_REASON:Payment rejected in demo mode}
```

Değerler uygulama başlarken okunur. Mod değiştirmek için container'ı yeni ortam değişkeniyle yeniden oluşturun (compose örneği infra README'de).

## Idempotency

- `payments.order_id` üzerinde **unique constraint** vardır.
- Aynı `orderId` için ikinci bir `order.created` geldiğinde yeni ödeme kaydı oluşturulmaz ve yeni karar event'i yayınlanmaz.
- Mükerrer mesaj `payment_event_logs` tablosuna `DUPLICATE_IGNORED` aksiyonuyla yazılır.
- Kayıt + event yayını tek transaction içinde yürütülür; Kafka yayını başarısız olursa transaction geri alınır ve mesaj Kafka tarafından yeniden teslim edilir.

## Kafka sözleşmesi

Ortak zarf (bu repo kendi contract sınıflarını içerir):

```json
{
  "eventId": "uuid",
  "eventType": "order.created",
  "correlationId": "uuid",
  "timestamp": "ISO-8601",
  "payload": {}
}
```

### Tüketilen: `order.created`

- **Topic:** `order.created` — consumer group: `payment-service`
- **Payload:**

```json
{
  "orderId": "uuid",
  "checkoutId": "uuid",
  "userId": "demo-user",
  "totalAmount": 3899.70
}
```

- `correlationId` alınan zarfın değeriyle korunur; yoksa `checkoutId` kullanılır.
- Bozuk JSON / eksik zorunlu alan içeren mesajlar loglanıp atlanır.

### Üretilen: `payment.approved`

- **Topic / eventType:** `payment.approved` — **Key:** `orderId`
- **Payload (`APPROVE` modu):**

```json
{
  "paymentId": "uuid",
  "orderId": "uuid",
  "checkoutId": "uuid",
  "userId": "demo-user",
  "amount": 3899.70,
  "status": "APPROVED"
}
```

### Üretilen: `payment.rejected`

- **Topic / eventType:** `payment.rejected` — **Key:** `orderId`
- **Payload (`REJECT` modu):**

```json
{
  "paymentId": "uuid",
  "orderId": "uuid",
  "checkoutId": "uuid",
  "userId": "demo-user",
  "amount": 3899.70,
  "status": "REJECTED",
  "reason": "Insufficient funds (demo)"
}
```

## Veritabanı tabloları (`payment_db`)

| Tablo | Amaç | Önemli alanlar |
|---|---|---|
| `payments` | Ödeme kararı kaydı | `id`, `order_id` (unique), `checkout_id`, `user_id`, `amount`, `status` (`APPROVED`/`REJECTED`), `reason`, `created_at` |
| `payment_event_logs` | Tüketilen eventlerin işlem logu | `id`, `event_id`, `event_type`, `order_id`, `action` (`APPROVED`, `REJECTED`, `DUPLICATE_IGNORED`), `detail`, `created_at` |

Şema demo için `spring.jpa.hibernate.ddl-auto=update` ile oluşturulur.

## API

Bu servisin iş kuralı REST endpoint'i yoktur; yalnızca sağlık kontrolü sunar:

- `GET /actuator/health` — port `8084`

Ödeme kararlarını sorgulamak için PostgreSQL:

```bash
docker compose exec postgres psql -U postgres -d payment_db \
  -c "SELECT id, order_id, status, amount, reason FROM payments ORDER BY created_at DESC;"
```

## Ortam değişkenleri

| Değişken | Varsayılan | Açıklama |
|---|---|---|
| `PAYMENT_MODE` | `APPROVE` | `APPROVE` veya `REJECT` |
| `PAYMENT_REJECT_REASON` | `Payment rejected in demo mode` | `REJECT` modunda `payment.rejected.reason` değeri |
| `DB_HOST` | `localhost` | PostgreSQL host'u |
| `DB_PORT` | `5432` | PostgreSQL portu |
| `DB_NAME` | `payment_db` | Veritabanı adı |
| `DB_USER` | `postgres` | PostgreSQL kullanıcısı |
| `DB_PASSWORD` | `postgres` | PostgreSQL şifresi |
| `KAFKA_BOOTSTRAP_SERVERS` | `localhost:9092` | Kafka bootstrap adresi |
| `SERVER_PORT` | `8084` | HTTP portu |

## Derleme ve test

Gereksinimler: JDK 25 (veya Docker). Maven Wrapper dahildir.

```bash
# 4 birim testi (PaymentProcessorTest: approve, reject, duplicate, invalid payload)
./mvnw test

# Paketleme / Docker imajı
./mvnw -DskipTests package
docker build -t k-ecommerce-payment-service .
```

## Yapı

```
src/main/java/com/kecommerce/payment
├── config      PaymentProperties (payment.mode, payment.reject-reason)
├── contract    EventEnvelope, OrderCreatedPayload, PaymentApprovedPayload, PaymentRejectedPayload
├── domain      Payment, PaymentEventLog, PaymentMode, PaymentStatus
├── kafka       OrderCreatedListener, PaymentEventPublisher
├── repository  PaymentRepository, PaymentEventLogRepository
└── service     PaymentProcessor
```

## Notlar

- `payment.approved` / `payment.rejected` eventleri `orderId` key'i ile yayınlanır; consumer'lar (order-service) durum geçişlerini idempotent yönetir.
- Kafka yayını 5 saniye timeout ile senkron beklenir.
- Bu bir demo karar motorudur; gerçek kart/PSP entegrasyonu, 3DS, iade ve kısmi ödeme kapsam dışıdır.
