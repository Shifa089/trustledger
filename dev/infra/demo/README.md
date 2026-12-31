# TrustLedger live demo on AWS (Day 33, ADR 0024)

One EC2 instance runs the whole stack with Docker Compose behind Caddy (automatic HTTPS). Every push to the default
branch builds multi-arch images, pushes them to GitHub Container Registry and deploys them through SSM Run Command
(GitHub OIDC, no SSH, no stored AWS keys); then `scripts/smoke.sh` runs against the public URL. A cron job resets all
demo data every night.

```
internet ──443──> Caddy (web image: React build in /srv)
                    ├── /            -> React app
                    ├── /api/*       -> core-app :8080           ──> S3 (instance role)
                    ├── /aml-api/*   -> risk-aml-service :8081
                    ├── /auth/*      -> Keycloak :8080 (realm "demo"; /auth/admin, account console: 403)
                    └── /actuator/health (+ /aml-api/actuator/health); every other actuator path: 403
          internal only: PostgreSQL, Redis, Kafka, Mailpit (UI on the instance's loopback)
```

| File | What it is |
| --- | --- |
| `docker-compose.demo.yml` | The stack, memory limits (about 5.4 GB in total) |
| `Caddyfile` | Routing, blocked paths, security headers, HTTPS |
| `keycloak/realm-demo.json` | Realm `demo`: six demo users, one public password, no OTP, no self-registration |
| `postgres/10-keycloak-db.sh` | Creates Keycloak's database on the first start |
| `demo.env.example` | Template for `/opt/trustledger/.env` on the instance |
| `compose.sh`, `deploy.sh` | `docker compose` with the right env file and tag; deploy with automatic fallback |
| `../../scripts/reset-demo.sh` | Nightly reset (cron) |
| `aws/*` | IAM policies, S3 lifecycle rule, the SSM document `TrustLedger-Deploy` |

You run every command in this file yourself. Commands marked **(PC)** run in Git Bash on your computer, from the
repository's `dev/` folder, with the AWS CLI v2 signed in as your admin user (`aws configure`). Commands marked
**(instance)** run in an SSM session on the instance.

> Git Bash rewrites arguments that start with `/` into Windows paths (`/aws/service/...` would break). Run this once
> per Git Bash window before the AWS commands: `export MSYS_NO_PATHCONV=1`

---

## 0. Cost, and what you need

- **Cost (approximate, check the AWS pricing pages):** `t4g.large` on demand in Mumbai about USD 49/month, 30 GB gp3
  about USD 3, the public IPv4 address about USD 4, S3 and data transfer cents. About **USD 55-60/month** while it
  runs. Check which free credits your account has (Billing → Credits). Stopping the instance stops the instance
  charge, but the disk and the Elastic IP keep costing money; step 15 removes everything.
- An AWS account with MFA on the root user and an admin IAM user (or IAM Identity Center) for daily use.
- AWS CLI v2 on your PC. For port forwarding (Mailpit, step 13) also the
  [Session Manager plugin](https://docs.aws.amazon.com/systems-manager/latest/userguide/session-manager-working-with-install-plugin.html).
- A domain, or a free DuckDNS subdomain (step 5). Not needed until step 5.
- Razorpay in **Test Mode** (your test keys; step 11).
- This branch merged into the default branch (step 6 downloads the env template from there).

Set these once per Git Bash window **(PC)**:

```bash
export MSYS_NO_PATHCONV=1
export AWS_REGION=ap-south-1 AWS_DEFAULT_REGION=ap-south-1
ACCOUNT_ID=$(aws sts get-caller-identity --query Account --output text)
KYC_BUCKET=trustledger-demo-kyc-$ACCOUNT_ID
PRIVACY_BUCKET=trustledger-demo-exports-$ACCOUNT_ID
WORK=$(mktemp -d)   # filled-in copies of the policy templates go here, not into Git
echo "account $ACCOUNT_ID"
```

## 1. Budget alarm first (PC)

An e-mail when the month's actual cost passes USD 40, and when the forecast passes USD 60. Use your own address.

```bash
aws budgets create-budget --account-id "$ACCOUNT_ID" \
  --budget '{"BudgetName":"trustledger-demo","BudgetLimit":{"Amount":"60","Unit":"USD"},"TimeUnit":"MONTHLY","BudgetType":"COST"}' \
  --notifications-with-subscribers '[
    {"Notification":{"NotificationType":"ACTUAL","ComparisonOperator":"GREATER_THAN","Threshold":40,"ThresholdType":"ABSOLUTE_VALUE"},
     "Subscribers":[{"SubscriptionType":"EMAIL","Address":"you@example.com"}]},
    {"Notification":{"NotificationType":"FORECASTED","ComparisonOperator":"GREATER_THAN","Threshold":60,"ThresholdType":"ABSOLUTE_VALUE"},
     "Subscribers":[{"SubscriptionType":"EMAIL","Address":"you@example.com"}]}]'
```

## 2. S3 buckets (PC)

Two private buckets (KYC documents, data exports). New buckets have Block Public Access and SSE-S3 encryption on by
default; the commands state it anyway. The lifecycle rule deletes every object after one day: the nightly reset
empties the database, so nothing points at older objects.

```bash
for b in "$KYC_BUCKET" "$PRIVACY_BUCKET"; do
  aws s3api create-bucket --bucket "$b" --create-bucket-configuration LocationConstraint=ap-south-1
  aws s3api put-public-access-block --bucket "$b" --public-access-block-configuration \
    BlockPublicAcls=true,IgnorePublicAcls=true,BlockPublicPolicy=true,RestrictPublicBuckets=true
  aws s3api put-bucket-encryption --bucket "$b" --server-side-encryption-configuration \
    '{"Rules":[{"ApplyServerSideEncryptionByDefault":{"SSEAlgorithm":"AES256"}}]}'
  aws s3api put-bucket-lifecycle-configuration --bucket "$b" --lifecycle-configuration file://infra/demo/aws/s3-lifecycle.json
done
```

The browser opens documents and exports through presigned links (navigation and `<img>`, never `fetch`), so the
buckets need no CORS rule.

## 3. Instance role (PC)

The instance gets S3 access to exactly these two buckets, plus what SSM needs. No access keys anywhere.

```bash
aws iam create-role --role-name trustledger-demo-instance \
  --assume-role-policy-document file://infra/demo/aws/instance-trust-policy.json
sed -e "s/KYC_BUCKET/$KYC_BUCKET/" -e "s/PRIVACY_BUCKET/$PRIVACY_BUCKET/" \
  infra/demo/aws/instance-s3-policy.json > "$WORK/instance-s3-policy.json"
aws iam put-role-policy --role-name trustledger-demo-instance --policy-name trustledger-demo-s3 \
  --policy-document "file://$WORK/instance-s3-policy.json"
aws iam attach-role-policy --role-name trustledger-demo-instance \
  --policy-arn arn:aws:iam::aws:policy/AmazonSSMManagedInstanceCore
aws iam create-instance-profile --instance-profile-name trustledger-demo-instance
aws iam add-role-to-instance-profile --instance-profile-name trustledger-demo-instance \
  --role-name trustledger-demo-instance
```

## 4. Security group, instance, Elastic IP (PC)

Only 80 and 443 are open (443/udp for HTTP/3). No port 22 and no key pair: you connect with SSM Session Manager.

```bash
VPC_ID=$(aws ec2 describe-vpcs --filters Name=is-default,Values=true --query 'Vpcs[0].VpcId' --output text)
SG_ID=$(aws ec2 create-security-group --group-name trustledger-demo --vpc-id "$VPC_ID" \
  --description "TrustLedger live demo: HTTP and HTTPS only" --query GroupId --output text)
aws ec2 authorize-security-group-ingress --group-id "$SG_ID" --ip-permissions \
  'IpProtocol=tcp,FromPort=80,ToPort=80,IpRanges=[{CidrIp=0.0.0.0/0}]' \
  'IpProtocol=tcp,FromPort=443,ToPort=443,IpRanges=[{CidrIp=0.0.0.0/0}]' \
  'IpProtocol=udp,FromPort=443,ToPort=443,IpRanges=[{CidrIp=0.0.0.0/0}]'

AMI_ID=$(aws ssm get-parameter --query Parameter.Value --output text \
  --name /aws/service/canonical/ubuntu/server/24.04/stable/current/arm64/hvm/ebs-gp3/ami-id)

# IMDSv2 only, hop limit 2: containers can reach the instance role's credentials (S3), nothing older than v2 works.
# CPU credits "standard": a long CPU spike is slowed down instead of billed extra ("unlimited" is t4g's default).
INSTANCE_ID=$(aws ec2 run-instances --image-id "$AMI_ID" --instance-type t4g.large \
  --security-group-ids "$SG_ID" --iam-instance-profile Name=trustledger-demo-instance \
  --metadata-options HttpTokens=required,HttpPutResponseHopLimit=2,HttpEndpoint=enabled \
  --credit-specification CpuCredits=standard \
  --block-device-mappings '[{"DeviceName":"/dev/sda1","Ebs":{"VolumeSize":30,"VolumeType":"gp3","Encrypted":true,"DeleteOnTermination":true}}]' \
  --tag-specifications 'ResourceType=instance,Tags=[{Key=Name,Value=trustledger-demo}]' \
  --query 'Instances[0].InstanceId' --output text)
echo "instance $INSTANCE_ID"
# "Invalid IAM Instance Profile": the profile from step 3 is a few seconds old; wait 15 s and run it again.

ALLOC_ID=$(aws ec2 allocate-address --domain vpc --query AllocationId --output text)
aws ec2 wait instance-running --instance-ids "$INSTANCE_ID"
aws ec2 associate-address --instance-id "$INSTANCE_ID" --allocation-id "$ALLOC_ID"
PUBLIC_IP=$(aws ec2 describe-addresses --allocation-ids "$ALLOC_ID" --query 'Addresses[0].PublicIp' --output text)
echo "public IP $PUBLIC_IP"
```

Write down `INSTANCE_ID`, `ALLOC_ID`, `SG_ID` and `PUBLIC_IP` (teardown needs them).

## 5. Domain

Point the name at `PUBLIC_IP` with an **A record**:
- Your own domain: an A record at your DNS provider, e.g. `trustledger.example.com -> PUBLIC_IP`.
- DuckDNS (free): sign in at duckdns.org, add a subdomain, set its IP to `PUBLIC_IP` -> `<name>.duckdns.org`.

Check from your PC until it answers with the IP: `nslookup <domain>`. Caddy can only get a certificate once this works
(it asks Let's Encrypt, which connects to port 80 of that name).

## 6. Docker and the secrets file (instance)

Open a shell: EC2 console → Instances → `trustledger-demo` → **Connect** → **Session Manager** → Connect (or
`aws ssm start-session --target $INSTANCE_ID` with the plugin). You are `ssm-user`; use `sudo`.

```bash
sudo apt-get update && sudo apt-get -y upgrade

# Docker Engine and the compose plugin from Docker's apt repository (docs.docker.com/engine/install/ubuntu).
sudo install -m 0755 -d /etc/apt/keyrings
sudo curl -fsSL https://download.docker.com/linux/ubuntu/gpg -o /etc/apt/keyrings/docker.asc
sudo chmod a+r /etc/apt/keyrings/docker.asc
echo "deb [arch=$(dpkg --print-architecture) signed-by=/etc/apt/keyrings/docker.asc] https://download.docker.com/linux/ubuntu $(. /etc/os-release && echo "$VERSION_CODENAME") stable" \
  | sudo tee /etc/apt/sources.list.d/docker.list > /dev/null
sudo apt-get update
sudo apt-get install -y docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin
sudo systemctl enable --now docker
sudo docker compose version

# 2 GB swap for the OS only (the containers' memswap_limit equals their limit: they never swap).
sudo fallocate -l 2G /swapfile && sudo chmod 600 /swapfile && sudo mkswap /swapfile && sudo swapon /swapfile
echo '/swapfile none swap sw 0 0' | sudo tee -a /etc/fstab
```

The secrets file, from the template on the default branch, with every password and key generated here:

```bash
sudo mkdir -p /opt/trustledger/releases /opt/trustledger/state
sudo curl -fsSL -o /opt/trustledger/.env \
  https://raw.githubusercontent.com/Shifa089/trustledger/master/dev/infra/demo/demo.env.example
sudo chmod 600 /opt/trustledger/.env

gen() { openssl rand -base64 32 | tr -d '/+=' | cut -c1-32; }
sudo sed -i \
  -e "s|^POSTGRES_PASSWORD=.*|POSTGRES_PASSWORD=$(gen)|" \
  -e "s|^KEYCLOAK_DB_PASSWORD=.*|KEYCLOAK_DB_PASSWORD=$(gen)|" \
  -e "s|^REDIS_PASSWORD=.*|REDIS_PASSWORD=$(gen)|" \
  -e "s|^KC_BOOTSTRAP_ADMIN_PASSWORD=.*|KC_BOOTSTRAP_ADMIN_PASSWORD=$(gen)|" \
  -e "s|^TRUSTLEDGER_CRYPTO_KEY=.*|TRUSTLEDGER_CRYPTO_KEY=$(openssl rand -base64 32)|" \
  -e "s|^TRUSTLEDGER_CRYPTO_INDEX_KEY=.*|TRUSTLEDGER_CRYPTO_INDEX_KEY=$(openssl rand -base64 32)|" \
  /opt/trustledger/.env
sudo nano /opt/trustledger/.env
```

In the editor set: `DEMO_DOMAIN` (step 5, no `https://`), `ACME_EMAIL` (yours), `TRUSTLEDGER_DEMO_USER_PASSWORD` (the
public demo password, e.g. `TrustLedger-Demo-2026`; it will be on the landing page, so not one you use anywhere),
the three `RAZORPAY_*` test values (the webhook secret is any long random string you also type in step 11), and the
two bucket names from step 2 (`trustledger-demo-kyc-<account id>`, `trustledger-demo-exports-<account id>`).
Save with Ctrl+O, Enter, Ctrl+X. Never copy this file off the instance.

## 7. Deploy role for GitHub and the SSM document (PC)

The OIDC provider lets GitHub Actions ask AWS for short-lived credentials. The role accepts only this repository's
`demo` environment and may only run `TrustLedger-Deploy` on this one instance.

```bash
aws iam create-open-id-connect-provider --url https://token.actions.githubusercontent.com \
  --client-id-list sts.amazonaws.com
# (Already exists? Fine, skip it. An old CLI that insists on --thumbprint-list: add
#  --thumbprint-list 6938fd4d98bab03faadb97b34396831e3780aea1; AWS doesn't use it for GitHub anymore.)

sed "s/ACCOUNT_ID/$ACCOUNT_ID/" infra/demo/aws/github-oidc-trust-policy.json > "$WORK/github-trust.json"
aws iam create-role --role-name trustledger-demo-github-deploy --max-session-duration 3600 \
  --assume-role-policy-document "file://$WORK/github-trust.json"
sed -e "s/ACCOUNT_ID/$ACCOUNT_ID/g" -e "s/REGION/$AWS_REGION/g" -e "s/INSTANCE_ID/$INSTANCE_ID/g" \
  infra/demo/aws/github-deploy-policy.json > "$WORK/github-deploy.json"
aws iam put-role-policy --role-name trustledger-demo-github-deploy --policy-name trustledger-demo-deploy \
  --policy-document "file://$WORK/github-deploy.json"
aws iam get-role --role-name trustledger-demo-github-deploy --query Role.Arn --output text   # -> AWS_DEPLOY_ROLE_ARN

aws ssm create-document --name TrustLedger-Deploy --document-type Command --document-format YAML \
  --content file://infra/demo/aws/ssm-deploy-document.yaml
aws ssm describe-instance-information --filters "Key=InstanceIds,Values=$INSTANCE_ID" \
  --query 'InstanceInformationList[0].PingStatus' --output text   # must print Online
```

A forked repository? Replace `Shifa089/trustledger` in `github-oidc-trust-policy.json` and in the document's
download URL.

## 8. GitHub settings

1. **Settings → Environments → New environment** `demo`. Optional: *Deployment branches* → only the default branch.
2. **Settings → Secrets and variables → Actions → Variables → New repository variable** (repository variables, not
   environment variables: the deploy job's `if` reads them). No secrets are needed.

| Variable | Value |
| --- | --- |
| `DEMO_DOMAIN` | the domain from step 5, without `https://` |
| `DEMO_USER_PASSWORD` | exactly `TRUSTLEDGER_DEMO_USER_PASSWORD` from the instance's `.env` (public: landing page) |
| `AWS_REGION` | `ap-south-1` |
| `AWS_DEPLOY_ROLE_ARN` | the ARN printed in step 7 |
| `DEMO_INSTANCE_ID` | `INSTANCE_ID` from step 4 |
| `DEMO_VIDEO_URL` | optional: the demo video link for the landing page |

With the GitHub CLI instead: `gh variable set DEMO_DOMAIN --body trustledger.example.com` (and so on).

## 9. First deploy

1. Push to (or merge into) the default branch. CI runs the tests, builds and pushes the images
   (`ghcr.io/shifa089/trustledger-{core-app,risk-aml-service,web}:<sha>` and `:latest`), then the deploy job.
2. **The first time only:** GHCR creates the three packages as **private**, so the instance can't pull them and the
   deploy fails with `denied`/`unauthorized`. On GitHub: your profile → **Packages** → each `trustledger-*` package →
   **Package settings** → **Change visibility** → **Public**. Then open the failed run → **Re-run failed jobs**.
3. The deploy job prints the instance's output (pull, start, "release <sha> is live"), then the smoke test:
   health of both apps, a token for customer1 and customer2, one ₹1.00 transfer and its idempotent replay.
4. Open `https://<domain>`. The first start takes a few minutes (Keycloak builds itself, Flyway, the seed).

On the instance, the state is in `/opt/trustledger`: `current` points at the live release, `state/current-tag` and
`state/previous-tag` hold the SHAs.

## 10. Nightly reset (instance)

21:30 UTC is 03:00 India time, after the 02:00 reconciliation run. About 2-4 minutes of downtime.

```bash
echo '30 21 * * * root /opt/trustledger/current/scripts/reset-demo.sh --yes >> /var/log/trustledger-reset.log 2>&1' \
  | sudo tee /etc/cron.d/trustledger-reset
sudo chmod 644 /etc/cron.d/trustledger-reset
printf '/var/log/trustledger-reset.log {\n  weekly\n  rotate 4\n  compress\n  missingok\n}\n' \
  | sudo tee /etc/logrotate.d/trustledger-reset

# Try it once by hand now (Day 33 check), then log in as customer1: the balance is ₹50,000.00 again.
sudo /opt/trustledger/current/scripts/reset-demo.sh --yes
```

## 11. Razorpay test-mode webhook

Razorpay Dashboard → switch to **Test Mode** → **Account & Settings** → **Webhooks** → **Add New Webhook**:
- Webhook URL: `https://<domain>/api/v1/webhooks/razorpay`
- Secret: exactly `RAZORPAY_WEBHOOK_SECRET` from the instance's `.env`
- Alert e-mail: yours
- Active events: `payment.captured` and `payment.failed`

Then sign in as customer1 → **Add money** → pay with a Razorpay test card (docs/e2e-razorpay.md). The balance goes up
when the signed webhook arrives (a few seconds), or at the latest when the reconciler runs (every 5 minutes). Webhook
deliveries and their response codes are listed in the same dashboard page. If Checkout doesn't open, the browser
console names the host the CSP refused: add it to the `Content-Security-Policy` line in `Caddyfile`.

## 12. Uptime monitor

A free monitor (e.g. UptimeRobot, 5-minute interval) with two checks, so you know the link works before an
interview:
- HTTP(s) `https://<domain>/`
- Keyword `https://<domain>/actuator/health`, keyword `UP`

The nightly reset makes them fail for a few minutes around 21:30 UTC; that is expected.

## 13. Operating it (instance)

```bash
C=/opt/trustledger/current/infra/demo/compose.sh
sudo $C ps                                   # every container should be "healthy"
sudo $C logs -f --tail 100 core-app          # JSON logs; also keycloak, caddy, risk-aml-service
sudo docker stats --no-stream                # memory per container against its limit
sudo $C restart core-app
```

Mailpit (notification e-mails), from your PC with the Session Manager plugin, then open http://localhost:8025:

```bash
aws ssm start-session --target "$INSTANCE_ID" --document-name AWS-StartPortForwardingSession \
  --parameters portNumber=8025,localPortNumber=8025
```

## 14. Rolling back to the previous image tag

Every image is tagged with its commit SHA, and the instance remembers the release before the current one. Any of:

- **On the instance**, back to the previous release (its files and images are still there):
  `sudo /opt/trustledger/current/infra/demo/deploy.sh --rollback`. Running it again goes forward again.
- **From GitHub**, any older release: Actions → the CI run of that commit → **Re-run jobs** → `Deploy live demo`
  only (it deploys that run's SHA).
- **From your PC**, any SHA whose images exist:
  `aws ssm send-command --instance-ids "$INSTANCE_ID" --document-name TrustLedger-Deploy --parameters Tag=<sha>`

A deploy that doesn't get healthy within 10 minutes starts the previous release again by itself (`deploy.sh`), and
the CI job fails. Flyway migrations only go forward: an older image works on a newer schema as long as the newer
migrations only added tables and columns. If one didn't, roll back and then run the reset (step 10).

## 15. Day 33 checks

- [ ] `https://<domain>` shows a valid certificate (padlock), and `http://` redirects to `https://`.
- [ ] `curl -s -o /dev/null -w '%{http_code}\n' https://<domain>/auth/admin/` prints `403` (also `/actuator/metrics`).
- [ ] `sudo docker stats --no-stream` during a few test transfers: every container below its limit.
- [ ] A test-mode payment works on the live site (step 11).
- [ ] The nightly reset works when run by hand (step 10).
- [ ] The uptime monitor is watching the landing page and the health endpoint (step 12).
- [ ] `cd frontend && BASE_URL=https://<domain> TRUSTLEDGER_DEMO_USER_PASSWORD=<password> npm run e2e:live`

## 16. Teardown (PC)

When the job search is over, or to stop all costs. Order matters (an attached role can't be deleted).

```bash
aws ec2 terminate-instances --instance-ids "$INSTANCE_ID"
aws ec2 wait instance-terminated --instance-ids "$INSTANCE_ID"
aws ec2 release-address --allocation-id "$ALLOC_ID"
aws ec2 delete-security-group --group-id "$SG_ID"

for b in "$KYC_BUCKET" "$PRIVACY_BUCKET"; do aws s3 rb "s3://$b" --force; done

aws iam remove-role-from-instance-profile --instance-profile-name trustledger-demo-instance --role-name trustledger-demo-instance
aws iam delete-instance-profile --instance-profile-name trustledger-demo-instance
aws iam delete-role-policy --role-name trustledger-demo-instance --policy-name trustledger-demo-s3
aws iam detach-role-policy --role-name trustledger-demo-instance --policy-arn arn:aws:iam::aws:policy/AmazonSSMManagedInstanceCore
aws iam delete-role --role-name trustledger-demo-instance

aws iam delete-role-policy --role-name trustledger-demo-github-deploy --policy-name trustledger-demo-deploy
aws iam delete-role --role-name trustledger-demo-github-deploy
aws ssm delete-document --name TrustLedger-Deploy
aws iam delete-open-id-connect-provider \
  --open-id-connect-provider-arn "arn:aws:iam::$ACCOUNT_ID:oidc-provider/token.actions.githubusercontent.com"

aws budgets delete-budget --account-id "$ACCOUNT_ID" --budget-name trustledger-demo   # last, after the bill is clean
```

Then on GitHub delete the repository variables `AWS_DEPLOY_ROLE_ARN` and `DEMO_INSTANCE_ID` (the deploy job is skipped
again), and optionally the `trustledger-*` packages. Check **Billing → Bills** the next day: nothing from EC2 or S3
should keep running.
