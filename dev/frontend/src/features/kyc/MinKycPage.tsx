import { Link, Navigate, useNavigate } from 'react-router'
import { useKycOverview } from '@/api/kyc'
import { useConsents } from '@/api/privacy'
import { ErrorAlert } from '@/components/ErrorAlert'
import { ConsentStep } from './ConsentStep'
import { DemoDataNotice } from './DemoDataNotice'
import { MinKycForm } from './MinKycForm'

/**
 * /customer/kyc/min: first the consents (FR-ID-3), then the details. Someone already at MIN or FULL goes back to the
 * status page.
 */
export function MinKycPage() {
  const overview = useKycOverview()
  const consents = useConsents()
  const navigate = useNavigate()

  if (overview.isSuccess && overview.data.currentLevel !== 'NONE') {
    return <Navigate to="/customer/kyc" replace />
  }
  return (
    <div className="flex flex-col gap-6">
      <div>
        <h1 className="text-2xl font-semibold tracking-tight">Minimum KYC</h1>
        <p className="text-muted-foreground">
          Valid details give you a wallet straight away (the OTP check is simulated in this demo).{' '}
          <Link to="/customer/kyc" className="underline underline-offset-4">
            Back to KYC status
          </Link>
        </p>
      </div>
      <DemoDataNotice />
      {overview.isError && <ErrorAlert error={overview.error} title="Couldn't load your KYC status" />}
      {consents.isPending && <p className="text-sm text-muted-foreground">Loading your consents…</p>}
      {consents.isError && <ErrorAlert error={consents.error} title="Couldn't load your consents" />}
      {consents.isSuccess &&
        (consents.data.requiredGiven ? (
          <MinKycForm
            onDone={() => {
              void navigate('/customer', { state: { justOnboarded: true } })
            }}
          />
        ) : (
          <ConsentStep overview={consents.data} />
        ))}
    </div>
  )
}
