# ADR 0024: Live demo on one EC2 instance: Docker Compose behind Caddy, images on GHCR, deploy by SSM Run Command

- Status: Accepted
- Date: 2026-11-30
- Spec: docs/SPEC.md §10 ("AWS (recommended low-cost setup for the demo)", "Cost control"), §8 M14 (GitHub OIDC, SSM,
  "Caddy as reverse proxy for HTTPS"); build plan Day 33 (F5) "Frontend and live demo: hosting and public demo safety"

## Context

The frontend (ADR 0023) needs a public HTTPS address for interviewers. The full stack (two Spring apps, PostgreSQL,
Kafka, Keycloak, Redis, the web app) needs 6-8 GB of RAM. Decisions that are hard to change later and need a record:

- where it runs, and how containers on one machine share 8 GB;
- how one domain serves the app, both APIs and Keycloak, and what stays closed;
- where images live, how they are built for the instance's CPU, and how CI deploys without long-lived credentials;
- how a public payments demo stays safe when anyone can sign in.

No Maven or npm dependency is added. Caddy, GitHub Container Registry, AWS SSM and S3 are infrastructure.

## Decision

**One EC2 instance, `t4g.large` (Graviton, arm64, 8 GB) in `ap-south-1`**, running `infra/demo/docker-compose.demo.yml`:
both apps, PostgreSQL, Redis, Kafka (KRaft), Keycloak (production mode, own database), Mailpit (internal) and Caddy.
Every container has a memory limit (about 5.4 GB together); the JVMs size their heap from it with
`-XX:MaxRAMPercentage=70`. Kafka's heap is fixed at 384 MB, Redis has `maxmemory` with LRU eviction (PostgreSQL is
the authority for everything it holds). PostgreSQL in a container instead of RDS: one instance is cheaper and the demo
data is thrown away every night anyway; RDS stays the production answer in the SPEC's AWS setup.

**Caddy is the only entry point** (80/443; automatic Let's Encrypt certificate). `/` serves the React build, `/api/*`
goes to core-app with the path kept (so the Razorpay webhook is `https://<domain>/api/v1/webhooks/razorpay`),
`/aml-api/*` to risk-aml-service with the prefix stripped, `/auth/*` to Keycloak (`KC_HTTP_RELATIVE_PATH=/auth`).
Answered with 403 from the internet: Keycloak's admin console and admin API, the master realm, the demo realm's
account console, Keycloak's metrics and health, and every actuator endpoint except `/actuator/health` (which shows
details only to an ADMIN token). HSTS, nosniff, a referrer and a permissions policy on every response; a strict CSP
on the app (Razorpay Checkout's hosts, S3 for document previews; no inline scripts). One domain means no CORS at all.

**One web image for any domain.** The frontend's `VITE_*` URLs may be paths (`/`, `/aml-api`, `/auth/realms/demo`),
resolved against the serving origin at startup (`src/config.ts absoluteUrl`). So CI builds the web image without
knowing the domain, and the same image runs on any address.

**Images on GitHub Container Registry, multi-arch.** CI builds each architecture on a native runner
(`ubuntu-24.04` and `ubuntu-24.04-arm`, free for public repositories), pushes `<sha>-amd64` and `<sha>-arm64`, then
joins them into the multi-arch tags `<sha>` and `latest` with `docker buildx imagetools create`. No QEMU emulation,
no third-party action (ADR 0021): only the Docker CLI and `GITHUB_TOKEN` with `packages: write`.

**Deploy by SSM Run Command through GitHub OIDC, no SSH.** The deploy job exchanges its GitHub OIDC token for a
short-lived AWS role (plain `curl` and the preinstalled AWS CLI, again no third-party action). The role's trust policy
accepts only this repository's `demo` environment; its permission policy allows `ssm:SendCommand` on exactly one
SSM document (`TrustLedger-Deploy`) and one instance. The document takes only a commit SHA (`^[0-9a-f]{40}$`), so CI
can't send arbitrary shell. On the instance it downloads that commit's `dev/infra/demo` and `dev/scripts` from
GitHub and runs `deploy.sh <sha>`: pull, `docker compose up -d --wait`, and if the new release doesn't get healthy,
start the previous one again. Then CI runs `scripts/smoke.sh` against the public URL. No port 22 is open; the owner
uses SSM Session Manager.

**S3 through the instance role.** KYC documents and data exports go to two private S3 buckets with the code path
production would use (no endpoint override). The SDK's default credential chain picks up the instance role's
temporary credentials (IMDSv2, hop limit 2 for containers); no AWS key is in any file. A lifecycle rule deletes every
object after one day.

**Public demo safety.**
- A separate Keycloak realm `demo` (`infra/demo/keycloak/realm-demo.json`) with the six fixed demo users, one shared
  password that the landing page shows, no OTP, no self-registration, no password reset, no account-console roles.
  The project realm with OTP for staff stays as it is for local development.
- Brute-force protection is OFF in the demo realm, on purpose: the password is public, so a lockout protects nothing
  and would let any visitor lock every visitor out for 15 minutes.
- The Spring profile `demo` without `local`: JSON logs, no public Swagger, no checkout test page, no CORS.
- Razorpay test keys only (core-app refuses others). The TEST MODE banner stays on every page.
- `scripts/reset-demo.sh` runs from cron every night: drops and recreates both databases, empties Redis, recreates
  Kafka, then the stack starts again and Flyway, the demo seed and the realm import restore the demo state.
  The Caddy volumes (certificates) are never reset.
- Rate limits stay on (Bucket4j per user, ADR context M13); Mailpit's UI is on the instance's loopback only.

## Consequences

- One instance is a single point of failure, and the nightly reset means 2-4 minutes of downtime. Fine for a demo,
  and an honest interview topic (the production answer: managed services, several instances, blue-green deploys).
- Every push to the default branch deploys. The default branch's CI run is therefore never cancelled by a newer
  push, and the deploy job has its own concurrency group.
- Rollback is a deploy of an older SHA (re-run an older workflow's deploy job, send the SSM document with that SHA,
  or `deploy.sh --rollback` on the instance). Flyway migrations only go forward: an older image accepts a newer schema
  as long as the migrations only added things, which has been the rule so far.
- The demo password is public and baked into the public web image. That is the design: the accounts hold fake data
  that is deleted every night.
- Costs money while it runs (roughly USD 55/month); infra/demo/README.md has the teardown commands.

## Alternatives considered

- **SSH from CI** (the Day 33 prompt): simpler, but port 22 must be open to the internet (GitHub's runner addresses
  change) and a private key lives in GitHub secrets. SSM through OIDC has neither and matches SPEC M14.
- **Amazon ECR instead of GHCR**: would need AWS credentials in the image jobs too. GHCR works with `GITHUB_TOKEN`
  and public images need no pull credentials on the instance.
- **QEMU cross-building on one runner**: Maven and npm under emulation take many times longer; native arm64 runners
  are free for public repositories.
- **LocalStack on the instance for S3**: presigned links would point at a host the browser can't reach, and exposing
  LocalStack (which accepts any credentials) is not an option. Real S3 costs cents.
- **Oracle Cloud Always Free / Hetzner** (build plan): cheaper or free, but the AWS setup gives the SPEC's AWS
  talking points (IAM roles, OIDC, SSM, S3).
- **ECS Fargate, RDS, MSK**: the production shape, many times the cost of one instance for a demo.
