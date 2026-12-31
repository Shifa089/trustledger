# Changes

## DAY33 (F5): deploy the live demo (AWS)

**Goal:** TrustLedger at `https://<domain>` with HTTPS and automatic deploys (build plan "Frontend and live demo",
Day 33; SPEC §10 AWS, §8 M14). Branch: `feature/day33-live-demo`.

Agreed in the plan discussion: AWS (not GCP), real S3 through the instance role, deploy by **SSM Run Command through
GitHub OIDC instead of SSH** (no port 22, no stored keys; matches SPEC M14), images on GHCR, public repository, no
domain yet (everything reads it from a variable). Recorded in **ADR 0024**.

### Decisions

- **One `t4g.large` (Graviton arm64, 8 GB) in `ap-south-1`.** Every container has `mem_limit` = `memswap_limit`; the
  JVMs use `-XX:MaxRAMPercentage=70` (Keycloak too), Kafka a fixed 384 MB heap, Redis `maxmemory 96mb` with LRU.
  Limits add up to about 5.4 GB; measured locally after a smoke run: about 2.1 GB in use, largest Keycloak and Kafka at
  about 62% of their limits.
- **Caddy is the only open port.** `/` SPA, `/api/*` core-app (path kept: webhook at `/api/v1/webhooks/razorpay`),
  `/aml-api/*` AML service (prefix stripped), `/auth/*` Keycloak (production mode, `KC_HTTP_RELATIVE_PATH=/auth`,
  own database). 403 for `/auth/admin`, the master realm, the demo realm's account console, Keycloak metrics/health
  and every actuator path except `/actuator/health`. HSTS, nosniff, referrer and permissions policy everywhere, strict
  CSP on the SPA only (Keycloak has its own). Only `handle` blocks (sorted by path length); `handle_path` would run
  after the SPA catch-all.
- **One web image for every domain.** `VITE_*` URLs may be paths (`/`, `/aml-api`, `/auth/realms/demo`), resolved
  against `window.location.origin` (`src/config.ts absoluteUrl`). CI doesn't need to know the domain to build it.
- **Demo realm `demo`** (`infra/demo/keycloak/realm-demo.json`): the six users with the seeded IDs, one public
  password (`TRUSTLEDGER_DEMO_USER_PASSWORD`), no OTP, no registration, no password reset, an empty default role (no
  `manage-account`), `trustledger-smoke` client for the CI smoke test. **Brute-force protection off on purpose**: with
  a public password, a lockout only lets one visitor lock everyone out.
- **Apps run with Spring profile `demo` only** (no `local`): JSON logs, no public Swagger, no checkout page, no CORS.
  Configuration comes from environment variables in the compose file; no new application yml.
  `SERVER_FORWARD_HEADERS_STRATEGY=native`, so the audit trail and consent records see the visitor's IP, not Caddy's
  (closes the "behind a load balancer" note in `ConsentController`).
- **CI**: native `ubuntu-24.04-arm` runner for arm64 (free for public repos; no QEMU), push `<sha>-<arch>`, join into
  `<sha>` and `latest` with `docker buildx imagetools create`. Deploy job: GitHub OIDC token → `sts
  assume-role-with-web-identity` with plain `curl` and the preinstalled AWS CLI (no third-party action, ADR 0021) →
  `ssm send-command` of the document `TrustLedger-Deploy` with only the SHA (`allowedPattern ^[0-9a-f]{40}$`) → wait →
  `scripts/smoke.sh` against the public URL. The role may run only that document on only that instance.
- **On the instance**: the SSM document downloads that commit's `dev/infra/demo` and `dev/scripts` from GitHub into
  `/opt/trustledger/releases/<sha>` and runs its `deploy.sh`: pull, `compose up -d --wait` (10 minutes), and if it
  doesn't get healthy, start the previous release again and fail. `current` symlink plus `state/current-tag` and
  `previous-tag`; `deploy.sh --rollback`.
- **Default-branch CI runs are no longer cancelled by a newer push** (a deploy stopped halfway leaves two releases
  mixed); the deploy job has its own concurrency group too.
- **Nightly reset** (`scripts/reset-demo.sh --yes`, cron 21:30 UTC = 03:00 IST): stop apps and Keycloak, `DROP
  DATABASE ... WITH (FORCE)` for both databases, `FLUSHALL`, new Kafka volume, restart Mailpit, `up --wait`. Flyway,
  the existing `demo` seed and the realm import restore the demo state. Caddy volumes (certificates) never touched.
  S3 objects expire by lifecycle rule after one day. The existing seed was reused: no new seed code.

### Files

- New: `infra/demo/` (`docker-compose.demo.yml`, `Caddyfile`, `compose.sh`, `deploy.sh`, `demo.env.example`,
  `README.md`, `keycloak/realm-demo.json`, `postgres/10-keycloak-db.sh`, `aws/*.json`, `aws/ssm-deploy-document.yaml`),
  `scripts/reset-demo.sh`, `frontend/Dockerfile`, `frontend/.dockerignore`, `frontend/playwright.live.config.ts`,
  `frontend/e2e/live.spec.ts`, `frontend/src/config.test.ts`, `frontend/src/pages/SignInHint.test.tsx`,
  `core-app/src/test/.../shared/security/DemoRealmIT.java`, `docs/adr/0024-live-demo-on-one-ec2-instance.md`.
- Changed: `.github/workflows/ci.yml` (jobs `demo-config`, `images` as a matrix with push, `manifests`, `deploy`;
  concurrency), `scripts/smoke.sh` (`TRUSTLEDGER_REALM`), `frontend/src/config.ts` (`absoluteUrl`, `demoPassword`),
  `frontend/src/pages/LandingPage.tsx` (`SignInHint`), `frontend/src/vite-env.d.ts`, `frontend/.env.example`,
  `frontend/package.json` (`e2e:live`), `frontend/playwright.config.ts` (excludes `@live`),
  `frontend/tsconfig.node.json`, `KeycloakContainer` (`demoRealm()`), `KeycloakTokens` (`SMOKE_CLIENT`, `adminToken`,
  `get` with bearer, public `post`), `DemoSeedIdsTest` (both realm files), `ContainerImageTest` (CI rules of ADR
  0024), `CLAUDE.md` (one command line).

### Tests

- `DemoRealmIT` (19, real Keycloak with `realm-demo.json`): all six users get a token through `trustledger-smoke`
  without OTP and with exactly their role, audience `trustledger-api`, 5-minute tokens; customers have the seeded
  subjects; a wrong password is refused; the realm has no registration, reset, username edit or lockout; every user
  has only a password credential and no account-client role; the web client refuses the password grant, requires
  PKCE and redirects only to `https://demo.example.test`; `SecurityConfig.jwtDecoder` accepts a demo token with
  issuer + separate JWK URI and rejects it for another issuer.
- `DemoSeedIdsTest`: the seeded customer IDs are in both realm files.
- `ContainerImageTest`: the Day 25 check "CI pushes nothing" is replaced (pushing is now intended) by three checks:
  images are pushed only from the default branch after tests, scans, frontend and demo config, only to GHCR with
  `GITHUB_TOKEN` and with no AWS access; the workflow uses only `actions/*`; the deploy job is the only one with
  `id-token: write`, runs `TrustLedger-Deploy` with `Tag=$GITHUB_SHA` (no ssh/scp, no secrets) and then the smoke test.
- Frontend: `absoluteUrl` (paths, absolute URLs, slashes), `SignInHint` (live password shown / local text).
- `e2e/live.spec.ts` (`npm run e2e:live`, by hand against the live site): headers, banner, password, health
  without details, eight internal paths 403, customer1 login through Keycloak.
- CI `demo-config` on every push: compose resolves with the template, `caddy validate` with the web image's Caddy,
  shellcheck, JSON parse, `sh -n` of the SSM document's commands.

### Verification

- `./mvnw verify`: NOT completed. The first run had 1 failing unit test of 1372 (`ContainerImageTest`, the outdated
  "pushes nothing" check, rewritten above); the run after the fix was stopped by Claude Code because the PC ran low
  on memory. Run it again yourself. Passed separately: `ContainerImageTest`, `CiSecurityScanTest`,
  `DemoSeedIdsTest`, and `DemoRealmIT` (19).
- `npm run ci`: lint, type-check, 310 unit tests, build: passed.
- Locally, the real images built and the demo compose file started with `DEMO_DOMAIN=localhost` (Caddy's internal
  CA): every container healthy; `scripts/smoke.sh` against `https://localhost` with realm `demo` PASSED (health, tokens,
  `/me`, ₹1.00 transfer, idempotent replay); route table checked (200/401/403 as designed, http → https 308, issuer
  `https://localhost/auth/realms/demo`, immutable asset caching, headers present, no `Server` header); the three
  `@live` Playwright tests passed (real browser login); `reset-demo.sh` (copy without the root check, `flock` shimmed)
  restored the seed (journal entries 3 → 2, transfers 1 → 0) in about a minute and the smoke test passed again.
- actionlint and shellcheck clean; the SSM document's tar extraction tested on a GitHub-style tarball.

### Not done / noted

- Nothing ran on AWS or any server. `deploy.sh` was not run end to end locally (its `pull` needs the images on GHCR);
  the same `compose up --wait` path ran in the reset test. First real deploy: README step 9.
- First push creates the GHCR packages as private: make them public once, then re-run (README step 9).
- Razorpay Checkout's hosts are allowed as `*.razorpay.com` in the CSP; confirm in the browser console on the first
  test payment (README step 11).
- No domain yet: `DEMO_DOMAIN` is a repository variable and an `.env` value; the deploy job is skipped until it, the
  role ARN and the instance ID are set.
- The root `README.md` gets the live link on Day 34.

### What to learn from Day 33

- What makes a public payments demo safe: a separate realm with a public password and no lockout, test keys only,
  nightly reset, one open port, admin and actuator closed at the edge, no secrets in images or Git.
- How CI deploys without any stored credential: OIDC token → short-lived role → one SSM document with one validated
  parameter on one instance. Compare with an SSH key in GitHub secrets.
- Why the browser bundle uses paths: build once, run on any domain; and why that removes CORS entirely.
- Memory budgeting with container limits and `MaxRAMPercentage`, and reading `docker stats` against them.

## Update 2026-12-31: verify completed

- `./mvnw verify`: passed, no failures or skips: event-contracts 36, core-app 1,374 unit + 857 integration,
  risk-aml-service 146 unit + 72 integration. `npm run ci` (310 tests) and `npm run e2e` (3) passed too.
- One flaky unit test fixed on the way: `RazorpayGatewayAdapterTest.timeoutsAloneOpenTheCircuit…` expected the outer
  time limit to fire, but the HTTP read timeout has the same value and sometimes fires first. Both are timeouts; the
  test now accepts either.
