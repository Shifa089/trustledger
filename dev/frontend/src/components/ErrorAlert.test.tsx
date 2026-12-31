import { screen } from '@testing-library/react'
import { ApiError } from '@/api/errors'
import { RequireRole } from '@/auth/RequireRole'
import { fakeAuth, renderRoutes } from '@/test/render'
import { ErrorAlert } from './ErrorAlert'

const DETAIL = "The sender's wallet is frozen. Reject the transfer or unfreeze the wallet first."
const error = new ApiError(409, { errorCode: 'WALLET_FROZEN', detail: DETAIL })

function open(role: 'CUSTOMER' | 'COMPLIANCE_OFFICER' | 'ADMIN' | 'AUDITOR') {
  renderRoutes(
    [{ element: <RequireRole roles={[role]} />, children: [{ path: '/', element: <ErrorAlert error={error} /> }] }],
    { path: '/', auth: fakeAuth([role]).auth },
  )
}

describe('ErrorAlert', () => {
  it.each(['COMPLIANCE_OFFICER', 'ADMIN', 'AUDITOR'] as const)('tells %s exactly what the server said', (role) => {
    open(role)
    expect(screen.getByRole('alert')).toHaveTextContent('This wallet is frozen and cannot send or receive money.')
    expect(screen.getByRole('alert')).toHaveTextContent(DETAIL)
  })

  it('keeps the friendly text only for a customer', () => {
    open('CUSTOMER')
    expect(screen.getByRole('alert')).toHaveTextContent('This wallet is frozen and cannot send or receive money.')
    expect(screen.queryByText(DETAIL)).not.toBeInTheDocument()
  })
})
