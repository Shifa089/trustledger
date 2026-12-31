import type { AuditEvent, AuditOutcome, AuditQuery } from '@/api/operations'
import { addDays, isIsoDay, startOfIndianDay } from '@/lib/dates'
import { pageFrom } from '@/lib/staff'
import { UUID_PATTERN } from '../transfer/schemas'

export const AUDIT_PAGE_SIZE = 20

/** Entity types and actions the audit trail records today; the inputs accept any value. */
export const ENTITY_TYPES = [
  'USER',
  'KYC_CASE',
  'KYC_DOCUMENT',
  'WALLET',
  'TRANSFER',
  'TOPUP',
  'AML_CASE',
  'DATA_REQUEST',
  'RECONCILIATION_RUN',
]
export const ACTIONS = [
  'CONSENT_RECORDED',
  'KYC_SUBMITTED',
  'KYC_DOCUMENT_UPLOADED',
  'KYC_LEVEL_UPGRADED',
  'KYC_CASE_VERIFY',
  'KYC_CASE_APPROVE',
  'KYC_CASE_REJECT',
  'KYC_DOCUMENT_VIEW',
  'TRANSFER_COMPLETED',
  'TRANSFER_HELD',
  'TRANSFER_APPROVE',
  'TRANSFER_REJECT',
  'TOPUP_CAPTURED',
  'WALLET_CREATED',
  'WALLET_FREEZE',
  'WALLET_UNFREEZE',
  'WALLET_FROZEN',
  'WALLET_UNFROZEN',
  'AML_CASE_ASSIGNED',
  'AML_CASE_CLOSED',
  'AML_CASE_ESCALATED',
  'STR_REPORT_DOWNLOADED',
  'DATA_EXPORT_REQUESTED',
  'PERSONAL_DATA_ERASED',
  'RECONCILIATION_RUN',
]

export const AUDIT_FIELDS = ['entityType', 'entityId', 'actorId', 'action', 'outcome', 'from', 'to'] as const
export type AuditField = (typeof AUDIT_FIELDS)[number]

function isOutcome(value: string): value is AuditOutcome {
  return value === 'SUCCEEDED' || value === 'REJECTED'
}

/** What the event says happened; `errorCode` only for a refused request. */
export function outcomeOf(event: AuditEvent): { refused: boolean; errorCode: string | undefined } {
  const after = event.after
  if (typeof after !== 'object' || after === null || !('outcome' in after) || after.outcome !== 'REJECTED') {
    return { refused: false, errorCode: undefined }
  }
  return {
    refused: true,
    errorCode: 'errorCode' in after && typeof after.errorCode === 'string' ? after.errorCode : undefined,
  }
}

/** Recorded over a minute after it happened: worth telling the auditor (normal rows differ by milliseconds). */
export function recordedLate(event: AuditEvent): boolean {
  return Date.parse(event.recordedAt) - Date.parse(event.occurredAt) > 60_000
}

const CODE = /^[A-Z][A-Z0-9_]{0,63}$/

/**
 * The URL's filters as the API takes them. India-time days become instants: `from` is the start of that day and
 * `to` the start of the day after (the API's `to` is exclusive). Bad values are reported, never sent.
 */
export function toAuditQuery(search: URLSearchParams): { query: AuditQuery; problems: Partial<Record<AuditField, string>> } {
  const value = (key: AuditField) => (search.get(key) ?? '').trim()
  const problems: Partial<Record<AuditField, string>> = {}
  const code = (key: 'entityType' | 'action') => {
    const v = value(key).toUpperCase()
    if (v !== '' && !CODE.test(v)) problems[key] = 'Letters, digits and underscores only.'
    return v === '' || problems[key] !== undefined ? undefined : v
  }
  const uuid = (key: 'entityId' | 'actorId') => {
    const v = value(key)
    if (v !== '' && !UUID_PATTERN.test(v)) problems[key] = 'Enter a full ID (a UUID).'
    return v === '' || problems[key] !== undefined ? undefined : v.toLowerCase()
  }
  const day = (key: 'from' | 'to') => {
    const v = value(key)
    return v !== '' && isIsoDay(v) ? v : undefined
  }
  const outcome = value('outcome')
  const from = day('from')
  const to = day('to')
  if (from !== undefined && to !== undefined && from > to) problems.from = '"From" must not be after "To".'
  return {
    query: {
      entityType: code('entityType'),
      entityId: uuid('entityId'),
      actorId: uuid('actorId'),
      action: code('action'),
      outcome: isOutcome(outcome) ? outcome : undefined,
      from: from === undefined ? undefined : startOfIndianDay(from),
      to: to === undefined ? undefined : startOfIndianDay(addDays(to, 1)),
      page: pageFrom(search),
      size: AUDIT_PAGE_SIZE,
    },
    problems,
  }
}
