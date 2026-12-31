import { render, screen } from '@testing-library/react'
import { SignInHint } from './LandingPage'

describe('SignInHint', () => {
  it('shows the shared live demo password and says there is no OTP', () => {
    render(<SignInHint demoPassword="Demo-Only-123" />)

    expect(screen.getByTestId('demo-password')).toHaveTextContent('Demo-Only-123')
    expect(screen.getByText(/No OTP on the live demo/)).toBeInTheDocument()
    expect(screen.getByText(/reset every night/)).toBeInTheDocument()
  })

  it('points to the local .env password and the staff OTP outside the live demo', () => {
    render(<SignInHint demoPassword={undefined} />)

    expect(screen.queryByTestId('demo-password')).not.toBeInTheDocument()
    expect(screen.getByText(/TRUSTLEDGER_DEV_USER_PASSWORD/)).toBeInTheDocument()
    expect(screen.getByText(/also need an OTP/)).toBeInTheDocument()
  })
})
