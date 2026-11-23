/** Cross-tab refresh serialization. Never persist access/refresh credentials here. */
const LOCK = 'apseogage.refresh'
const CLAIMS = 'apseogage.refreshClaims'
// AUTH-05 refresh lifetime: 14 days. Keep claims across logout: another tab may still hold a copy.
const TTL = 14 * 24 * 60 * 60 * 1000
const MAX_CLAIMS = 4096

export async function withRefreshLock(run: () => Promise<boolean>): Promise<boolean> {
  // There is no atomic localStorage lock fallback. Unsupported/insecure browsers must log in again.
  if (!navigator.locks || !crypto.subtle) return false
  try {
    return await navigator.locks.request(LOCK, run)
  } catch {
    return false
  }
}

/** Called only while holding LOCK, before sending a one-use token to the server. */
export async function claimRefreshToken(token: string): Promise<boolean> {
  try {
    const digest = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(token))
    const key = Array.from(new Uint8Array(digest), byte => byte.toString(16).padStart(2, '0')).join('')
    const raw: unknown = JSON.parse(localStorage.getItem(CLAIMS) ?? '{}')
    if (!raw || typeof raw !== 'object' || Array.isArray(raw)) return false
    const now = Date.now()
    const claims: Record<string, number> = {}
    for (const [hash, timestamp] of Object.entries(raw)) {
      if (!/^[0-9a-f]{64}$/.test(hash) || typeof timestamp !== 'number' || !Number.isFinite(timestamp)) return false
      if (now - timestamp <= TTL) claims[hash] = timestamp
    }
    if (key in claims || Object.keys(claims).length >= MAX_CLAIMS) return false
    claims[key] = now
    localStorage.setItem(CLAIMS, JSON.stringify(claims))
    return true
  } catch {
    // Without a shared claim we cannot distinguish a cloned session or a lost rotation response.
    return false
  }
}
