import { Link, useSearchParams } from 'react-router'
import { useKycQueue, type DocumentsFilter } from '@/api/compliance'
import { useMe } from '@/api/me'
import type { KycStatus } from '@/api/types'
import { ErrorAlert } from '@/components/ErrorAlert'
import {
  EmptyState,
  Id,
  LoadingRows,
  PageHeader,
  Pager,
  StatusBadge,
  tableClass,
  tdClass,
  thClass,
} from '@/components/staff'
import { Button } from '@/components/ui/button'
import { formatDateTime } from '@/lib/dates'
import { pageFrom } from '@/lib/staff'
import { cn } from '@/lib/utils'
import { DOCUMENT_LABELS } from '../kyc/documents'

interface QueueTab {
  label: string
  status: KycStatus
  documents?: DocumentsFilter
  empty: string
}

/** A submitted case without its documents can't be verified, so it is not the officer's work yet. */
const TO_VERIFY: QueueTab = {
  label: 'To verify',
  status: 'SUBMITTED',
  documents: 'COMPLETE',
  empty: 'No cases to verify.',
}
const TABS: readonly QueueTab[] = [
  TO_VERIFY,
  {
    label: 'Waiting for documents',
    status: 'SUBMITTED',
    documents: 'WAITING',
    empty: 'No cases are waiting for documents.',
  },
  { label: 'Verified', status: 'VERIFIED', empty: 'No verified cases.' },
  { label: 'Approved', status: 'APPROVED', empty: 'No approved cases.' },
  { label: 'Rejected', status: 'REJECTED', empty: 'No rejected cases.' },
]

function tabFrom(search: URLSearchParams): QueueTab {
  if (search.get('documents') === 'WAITING') return TABS.find((tab) => tab.documents === 'WAITING') ?? TO_VERIFY
  const status = search.get('status')
  return TABS.find((tab) => tab.status === status) ?? TO_VERIFY
}

/**
 * /compliance/kyc: the full-KYC queue, oldest first (SPEC §5). Tab and page live in the URL. No personal data
 * here: the review page shows the address only once an officer opens a case.
 */
export function KycQueuePage() {
  const [search, setSearch] = useSearchParams()
  const tab = tabFrom(search)
  const page = pageFrom(search)
  const queue = useKycQueue(tab.status, tab.documents, page)
  const me = useMe()

  const go = (next: QueueTab, nextPage: number) => {
    const params = new URLSearchParams()
    if (next.status !== 'SUBMITTED') params.set('status', next.status)
    if (next.documents === 'WAITING') params.set('documents', 'WAITING')
    if (nextPage > 0) params.set('page', String(nextPage + 1))
    setSearch(params)
  }

  return (
    <div className="flex flex-col gap-6">
      <PageHeader
        title="KYC queue"
        intro="Full-KYC cases, oldest first. One officer verifies, a different officer approves (maker-checker)."
      />
      <div role="tablist" aria-label="Cases" className="flex flex-wrap gap-2">
        {TABS.map((value) => (
          <Button
            key={value.label}
            role="tab"
            aria-selected={value === tab}
            variant={value === tab ? 'default' : 'outline'}
            size="sm"
            onClick={() => {
              go(value, 0)
            }}
          >
            {value.label}
          </Button>
        ))}
      </div>

      <section aria-label="KYC cases" aria-busy={queue.isFetching} className="flex flex-col gap-4">
        {queue.isPending ? (
          <LoadingRows label="Loading KYC cases" />
        ) : queue.isError ? (
          <ErrorAlert error={queue.error} title="Couldn't load the KYC queue" />
        ) : queue.data.items.length === 0 ? (
          <EmptyState>{tab.empty}</EmptyState>
        ) : (
          <>
            <div className="overflow-x-auto">
              <table className={tableClass}>
                <caption className="sr-only">KYC cases: {tab.label}</caption>
                <thead className="border-b text-muted-foreground">
                  <tr>
                    <th scope="col" className={thClass}>Case</th>
                    <th scope="col" className={thClass}>Status</th>
                    <th scope="col" className={thClass}>Documents</th>
                    <th scope="col" className={thClass}>Submitted</th>
                    <th scope="col" className={thClass}>Updated</th>
                    <th scope="col" className={thClass}>
                      <span className="sr-only">Open</span>
                    </th>
                  </tr>
                </thead>
                <tbody>
                  {queue.data.items.map((item) => {
                    const mine = item.verifiedBy !== null && item.verifiedBy === me.data?.id
                    return (
                      <tr key={item.id} className="border-b last:border-0">
                        <td className={tdClass}>
                          <Id value={item.id} />
                        </td>
                        <td className={cn(tdClass, 'flex flex-wrap gap-1')}>
                          <StatusBadge value={item.status} />
                          {mine && <span className="text-xs text-muted-foreground">verified by you</span>}
                        </td>
                        <td className={tdClass}>{item.missingDocuments.length === 0
                            ? item.documents.length
                            : `Missing: ${item.missingDocuments.map((type) => DOCUMENT_LABELS[type]).join(', ')}`}
                        </td>
                        <td className={tdClass}>{formatDateTime(item.createdAt)}</td>
                        <td className={tdClass}>{formatDateTime(item.updatedAt)}</td>
                        <td className={tdClass}>
                          <Link className="text-primary underline-offset-4 hover:underline" to={`/compliance/kyc/${item.id}`}>
                            Review{' '}<span className="sr-only">case {item.id}</span>
                          </Link>
                        </td>
                      </tr>
                    )
                  })}
                </tbody>
              </table>
            </div>
            <Pager
              page={page}
              totalPages={queue.data.totalPages}
              totalElements={queue.data.totalElements}
              noun="cases"
              onPage={(next) => {
                go(tab, next)
              }}
            />
          </>
        )}
      </section>
    </div>
  )
}
