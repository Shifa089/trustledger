import { CircleAlert } from 'lucide-react'
import { use } from 'react'
import { isApiError } from '@/api/errors'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { StaffScreenContext } from './staffScreen'

/**
 * An API failure as the user should see it: the friendly message plus the correlation ID for support. On staff screens
 * also the server's own wording, which names the exact problem (which wallet is frozen, which document is missing).
 */
export function ErrorAlert({ error, title = 'Something went wrong' }: { error: unknown; title?: string }) {
  const message = isApiError(error) ? error.message : 'Something went wrong.'
  const staff = use(StaffScreenContext)
  const detail = staff && isApiError(error) && error.detail !== message ? error.detail : undefined
  const reference = isApiError(error) ? error.correlationId : undefined
  return (
    <Alert variant="destructive">
      <CircleAlert aria-hidden />
      <AlertTitle>{title}</AlertTitle>
      <AlertDescription>
        <p>{message}</p>
        {detail !== undefined && <p>{detail}</p>}
        {reference !== undefined && <p className="font-mono text-xs">Reference: {reference}</p>}
      </AlertDescription>
    </Alert>
  )
}
