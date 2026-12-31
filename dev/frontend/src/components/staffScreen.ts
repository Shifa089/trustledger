import { createContext } from 'react'

/**
 * True below a route that only staff roles can open (set by RequireRole). Officers get the server's own `detail` next to
 * the friendly message; customers never do, because it can say more than they should know (whose wallet is frozen).
 */
export const StaffScreenContext = createContext(false)
