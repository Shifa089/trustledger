import type { AuditEvent } from '@/api/operations'

/** Test data: one audit row, recorded as it happened. */
export function auditEvent(overrides: Partial<AuditEvent> = {}): AuditEvent {
  return {
    seq: 1,
    occurredAt: '2026-11-24T10:00:00Z',
    recordedAt: '2026-11-24T10:00:00Z',
    actorId: '00000000-0000-7000-8000-00000000c001',
    actorRole: 'COMPLIANCE_OFFICER',
    action: 'TRANSFER_APPROVE',
    entityType: 'TRANSFER',
    entityId: '00000000-0000-7000-8000-00000000d001',
    before: { status: 'HELD_FOR_REVIEW' },
    after: { status: 'COMPLETED', outcome: 'SUCCEEDED' },
    ip: '203.0.113.7',
    userAgent: null,
    correlationId: null,
    prevHash: '0'.repeat(64),
    hash: 'a'.repeat(64),
    ...overrides,
  }
}
