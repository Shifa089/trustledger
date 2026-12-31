# TrustLedger

**A regulated digital wallet: double-entry ledger, KYC with two-person approval, AML monitoring that freezes a wallet
by itself, and a tamper-evident audit trail.**

Java 25 · Spring Boot 4 · Spring Modulith · PostgreSQL · Kafka · Redis · Keycloak · React 19 + TypeScript

> Portfolio project. All users and data are fake, and payments use Razorpay **test mode** only.

| Live demo | Video | Run it yourself |
| --- | --- | --- |
| _Not live yet_ <!-- TODO live URL --> | _Coming_ <!-- TODO video URL --> | [Three commands](#run-it-locally) |

<!-- TODO screenshots: save them in dev/docs/images/ and replace this comment with 3 or 4 of them:
     customer dashboard, KYC review, AML case with an automatic freeze, audit chain verification. -->

## What it does

- **Customers** complete KYC, add money through Razorpay and send it to each other.
- **Compliance officers** review KYC (one verifies, a different one approves), decide on held transfers of ₹50,000 or
  more, and work AML cases.
- **The AML service** watches every money movement over Kafka. A high-risk pattern freezes the wallet without anyone
  clicking a button.
- **Auditors** read the audit trail and check with one click that nobody changed it.

## Architecture

```mermaid
flowchart LR
  Web[React web app] -->|JWT| Core[core-app<br/>modular monolith]
  Web -->|JWT| AML[risk-aml-service<br/>rules, cases, reports]
  Keycloak[(Keycloak<br/>MFA for staff)] -. tokens .-> Web
  Razorpay[Razorpay test mode] -->|signed webhook| Core
  Core <-->|versioned events,<br/>transactional outbox| Kafka[(Kafka)]
  Kafka <--> AML
  Core --> Data[(PostgreSQL, Redis, S3)]
  AML --> AmlData[(PostgreSQL<br/>own schema)]
```

One modular monolith plus one service that has a reason to be separate: an AML outage delays analysis, never a payment
([ADR 0007](dev/docs/adr/0007-separate-aml-service.md)).

## Five things worth a look

1. **Money can't be lost or created.** Every movement is a balanced journal entry, checked again by a database trigger.
   Wallets are locked in ID order, so opposite transfers can't deadlock, and 100 concurrent transfers never overdraw.
   [ADR 0004](dev/docs/adr/0004-pessimistic-locking.md) ·
   [concurrency test](dev/core-app/src/test/java/com/trustledger/core/payments/TransferConcurrencyIT.java)
2. **Retries are safe.** The same `Idempotency-Key` returns the first response; the same key with other details is
   refused. Events leave through a transactional outbox, and consumers ignore duplicates.
   [ADR 0005](dev/docs/adr/0005-outbox-with-spring-modulith.md)
3. **Tampering is detectable.** Every state-changing action, in both services, is written to a SHA-256 hash chain
   that an auditor can verify. A test fails when a new endpoint is not covered.
   [ADR 0008](dev/docs/adr/0008-hash-chained-audit.md)
4. **Personal data stays private.** PAN, date of birth, phone and address are encrypted per field and masked in
   responses and logs; customers can export or erase their data.
   [ADR 0009](dev/docs/adr/0009-field-encryption.md)
5. **Measured, including what missed.** Load-test results are published, also where the target was not met.
   [Performance report](dev/docs/perf.md)

Tests run against real PostgreSQL, Kafka, Redis, Keycloak and S3 (LocalStack) in containers, not mocks or H2.

## Run it locally

With Docker Desktop and Git Bash:

```bash
cd dev
cp .env.example .env    # then replace every change-me
docker compose -f infra/docker-compose.yml --profile apps up -d --build
scripts/smoke.sh        # health, a login and one ₹1.00 transfer
```

The web app, test users and developer setup are in the [full documentation](dev/README.md#7-run-locally-in-3-commands).

## More

[Full documentation](dev/README.md) · [Specification](dev/docs/SPEC.md) · [Design decisions](dev/docs/adr/) ·
[Security checklist](dev/docs/security-checklist.md) · [AML demo](dev/docs/aml-demo.md) ·
[API requests](dev/http/README.md) · [Development journal](dev/docs/journal/)

Licensed under the [MIT License](LICENSE).
