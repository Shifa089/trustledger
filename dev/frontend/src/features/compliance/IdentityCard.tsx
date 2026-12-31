import { useEffect } from 'react'
import { useRevealIdentity, type KycReviewCase } from '@/api/compliance'
import { ErrorAlert } from '@/components/ErrorAlert'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'

/** Clear values disappear by themselves, so an unattended screen doesn't keep showing them. */
export const REVEAL_MS = 60_000

/**
 * What the customer entered at minimum KYC, for comparing with the documents (FR-KYC-3). Masked until the officer asks:
 * each reveal is a new request and a new audit row. The clear values live in this component only, never in the cache.
 */
export function IdentityCard({ kycCase: c, revealMs = REVEAL_MS }: { kycCase: KycReviewCase; revealMs?: number }) {
  const { mutate, reset, data, error, isPending, isError } = useRevealIdentity(c.id)
  const underReview = c.status === 'SUBMITTED' || c.status === 'VERIFIED'
  const revealed = underReview ? data : undefined

  useEffect(() => {
    if (data === undefined) return
    const timer = setTimeout(reset, revealMs)
    return () => {
      clearTimeout(timer)
    }
  }, [data, reset, revealMs])

  const shown = revealed ?? c.identity
  return (
    <Card>
      <CardHeader>
        <CardTitle>Identity details</CardTitle>
        <CardDescription>
          Compare them with the documents. Every reveal is recorded in the audit log and hides again after a minute.
        </CardDescription>
      </CardHeader>
      <CardContent className="flex flex-col gap-4">
        {shown === null ? (
          <p className="text-sm text-muted-foreground">No identity details are stored for this customer.</p>
        ) : (
          <>
            <dl className="grid grid-cols-[max-content_1fr] gap-x-6 gap-y-1 text-sm" data-testid="identity">
              <dt className="text-muted-foreground">Name</dt>
              <dd>{shown.fullName}</dd>
              <dt className="text-muted-foreground">Date of birth</dt>
              <dd>{shown.dateOfBirth}</dd>
              <dt className="text-muted-foreground">PAN</dt>
              <dd className="font-mono">{shown.pan}</dd>
            </dl>
            {isError && <ErrorAlert error={error} title="Couldn't reveal the details" />}
            {underReview && (
              <div>
                <Button
                  variant="outline"
                  size="sm"
                  disabled={isPending}
                  onClick={() => {
                    if (revealed === undefined) mutate()
                    else reset()
                  }}
                >
                  {isPending ? 'Revealing…' : revealed === undefined ? 'Reveal' : 'Hide'}
                </Button>
              </div>
            )}
          </>
        )}
      </CardContent>
    </Card>
  )
}
