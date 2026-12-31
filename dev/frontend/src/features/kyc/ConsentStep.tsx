import { useState } from 'react'
import { useAcceptPolicies } from '@/api/privacy'
import type { ConsentOverview } from '@/api/types'
import { ErrorAlert } from '@/components/ErrorAlert'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'

const POLICIES = [
  {
    purpose: 'TERMS',
    label: 'I accept the terms of use',
    text: 'This is a demo wallet. It holds no real money, and you use it with fake data only.',
  },
  {
    purpose: 'PRIVACY',
    label: 'I accept the privacy policy',
    text: 'Your details are encrypted, shown masked, and used for KYC and transaction checks. You can export or erase them on the Privacy page.',
  },
] as const

/**
 * FR-ID-3: the first step of onboarding. Two separate boxes, never pre-ticked, both required; marketing is not asked
 * here. The server refuses minimum KYC without them (403 CONSENT_REQUIRED), so this screen is not the guard.
 */
export function ConsentStep({ overview }: { overview: ConsentOverview }) {
  const accept = useAcceptPolicies()
  const [ticked, setTicked] = useState<Readonly<Record<string, boolean>>>({})
  const all = POLICIES.every(({ purpose }) => ticked[purpose] === true)
  const { TERMS, PRIVACY } = overview.policyVersions
  // Accepted before, but a newer version was published since.
  const updated = overview.consents.some((c) => c.purpose !== 'MARKETING' && c.granted)

  return (
    <Card className="max-w-lg">
      <CardHeader>
        <CardTitle>{updated ? 'Our policies have changed' : 'Before you start'}</CardTitle>
        <CardDescription>Both are needed to open a wallet. We record what you accept, and when.</CardDescription>
      </CardHeader>
      <CardContent>
        <form
          aria-label="Consent"
          className="flex flex-col gap-5"
          onSubmit={(event) => {
            event.preventDefault()
            if (!all || accept.isPending || TERMS === undefined || PRIVACY === undefined) return
            accept.mutate([
              { purpose: 'TERMS', policyVersion: TERMS, granted: true },
              { purpose: 'PRIVACY', policyVersion: PRIVACY, granted: true },
            ])
          }}
        >
          {POLICIES.map(({ purpose, label, text }) => (
            <div key={purpose} className="flex items-start gap-3 text-sm">
              <input
                id={`consent-${purpose}`}
                type="checkbox"
                className="mt-0.5 size-4"
                aria-describedby={`consent-${purpose}-text`}
                checked={ticked[purpose] === true}
                onChange={(event) => {
                  setTicked({ ...ticked, [purpose]: event.target.checked })
                }}
              />
              <div>
                <label htmlFor={`consent-${purpose}`} className="font-medium">
                  {label}
                </label>{' '}
                <span className="text-muted-foreground">(version {overview.policyVersions[purpose]})</span>
                <p id={`consent-${purpose}-text`} className="text-muted-foreground">
                  {text}
                </p>
              </div>
            </div>
          ))}
          {accept.isError && <ErrorAlert error={accept.error} title="Your consent was not saved" />}
          <div>
            <Button type="submit" disabled={!all || accept.isPending}>
              {accept.isPending ? 'Saving…' : 'Accept and continue'}
            </Button>
          </div>
        </form>
      </CardContent>
    </Card>
  )
}
