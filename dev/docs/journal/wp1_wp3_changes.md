# WP1 to WP3 (2026-12-31)

From [IMPROVEMENT_PLAN.md](../IMPROVEMENT_PLAN.md). Three stacked branches: `feature/wp1-front-page`,
`feature/wp2-audit-coverage`, `feature/wp3-consent-kyc-review`.

## WP1: front page (R1, R2, R6, R7)

- Short root README with working `dev/` links, MIT licence, day logs in `docs/journal/`.
- `scripts/check-links.mjs` checks both READMEs in CI.
- Still open: screenshots, video and live URL (placeholders), and the GitHub description.

## WP2: every state change is audited (C1, C2, C5)

- New actions: TRANSFER_HELD, CONSENT_RECORDED, KYC_SUBMITTED, KYC_DOCUMENT_UPLOADED, DATA_EXPORT_REQUESTED, and from
  the AML service AML_CASE_ASSIGNED, AML_CASE_CLOSED, AML_CASE_ESCALATED, STR_REPORT_DOWNLOADED.
- AML path: `aml.case_actions` outbox (V6) → `AmlCaseActionV1` → `audit.processed_events` (V27) → the chain.
- Audit log screen: Succeeded/Refused badge with the reason, outcome filter, "Recorded later" note.
- `AuditCoverageIT` and `AmlAuditCoverageIT` fail for a state-changing endpoint without an action or an exemption.
- Limits: AML rows carry no IP or user agent, and refused AML requests are not recorded.

## WP3: consent, KYC review, error detail (C3, C4, C6, C7)

- `POST /kyc/min` answers 403 `CONSENT_REQUIRED` until the current TERMS and PRIVACY versions are accepted; consent step
  in onboarding; seeded users have consents.
- KYC review: masked name, date of birth and PAN; `POST /compliance/kyc-cases/{id}/reveal` shows them, with an audit row
  in the same transaction. The screen hides them again after a minute.
- Queue: "To verify" holds only cases with every required document; the rest are under "Waiting for documents".
- Staff screens show the server's `detail`; customers keep the friendly text only.
- Test helper for consent: `TestConsents`.
- Limit: seeded demo users have no stored identity details, so there is nothing to reveal for them (WP4).
