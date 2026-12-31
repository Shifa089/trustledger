import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import type { AuditEvent } from '@/api/operations'
import { fakeAuth, renderRoutes } from '@/test/render'
import { CORE, server } from '@/test/server'
import { AuditEventsPage } from './AuditEventsPage'
import { auditEvent } from './testEvents'

function setup(events: AuditEvent[]) {
  const outcomes: (string | null)[] = []
  server.use(
    http.get(`${CORE}/audit/events`, ({ request }) => {
      const outcome = new URL(request.url).searchParams.get('outcome')
      outcomes.push(outcome)
      const items = outcome === 'REJECTED' ? events.filter((e) => JSON.stringify(e.after).includes('REJECTED')) : events
      return HttpResponse.json({ items, page: 0, size: 20, totalElements: items.length, totalPages: 1 })
    }),
  )
  renderRoutes([{ path: '/audit/events', element: <AuditEventsPage /> }], {
    path: '/audit/events',
    auth: fakeAuth(['AUDITOR'], 'auditor1').auth,
  })
  return { user: userEvent.setup(), outcomes }
}

const REFUSED = auditEvent({ seq: 2, after: { outcome: 'REJECTED', errorCode: 'INVALID_STATE_TRANSITION' } })

describe('AuditEventsPage', () => {
  it('shows a refused request as refused, with the reason, next to a successful one', async () => {
    const { user } = setup([REFUSED, auditEvent()])

    const refused = (await screen.findByText('#2')).closest('tr')
    const succeeded = screen.getByText('#1').closest('tr')
    if (refused === null || succeeded === null) throw new Error('rows missing')
    expect(within(refused).getByText('Refused')).toBeInTheDocument()
    expect(within(refused).getByText('INVALID_STATE_TRANSITION')).toBeInTheDocument()
    expect(within(succeeded).getByText('Succeeded')).toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: 'Details of event 2' }))
    expect(screen.getByText('Why it was refused:')).toBeInTheDocument()
  })

  it('shows a domain fact, which has no outcome field, as succeeded', async () => {
    setup([auditEvent({ action: 'WALLET_CREATED', after: { status: 'ACTIVE' } })])

    const table = await screen.findByRole('table')
    expect(within(table).getByText('Succeeded')).toBeInTheDocument()
  })

  it('filters by outcome on the server', async () => {
    const { user, outcomes } = setup([REFUSED, auditEvent()])
    await screen.findByText('#1')

    await user.selectOptions(screen.getByLabelText('Outcome'), 'Refused')

    await vi.waitFor(() => {
      expect(screen.queryByText('#1')).not.toBeInTheDocument()
    })
    expect(screen.getByText('#2')).toBeInTheDocument()
    expect(outcomes).toEqual([null, 'REJECTED'])
  })

  it('says when an AML action joined the chain later than it happened', async () => {
    const { user } = setup([
      auditEvent({ action: 'AML_CASE_ESCALATED', entityType: 'AML_CASE', recordedAt: '2026-11-24T11:00:00Z' }),
    ])
    await screen.findByText('#1')
    await user.click(screen.getByRole('button', { name: 'Details of event 1' }))

    expect(screen.getByText('Recorded later:')).toBeInTheDocument()
  })
})
