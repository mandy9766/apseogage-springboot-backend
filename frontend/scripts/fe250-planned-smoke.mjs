// Run ONLY against the disposable BaselineE2eTest stack, never shared/dev/production data.
// node scripts/fe250-planned-smoke.mjs http://127.0.0.1:<gatewayPort> --owned-baseline-fixture
import assert from 'node:assert/strict'
import { randomUUID } from 'node:crypto'
import { setTimeout as delay } from 'node:timers/promises'

const origin = new URL(process.argv[2])
assert.equal(process.argv[3], '--owned-baseline-fixture')
assert.ok(['127.0.0.1', 'localhost', '[::1]'].includes(origin.hostname))
assert.equal(origin.protocol, 'http:')
let token
async function request(method, path, body, status = 200, headers = {}) {
  const response = await fetch(new URL(path, origin), {
    method,
    headers: { 'Content-Type': 'application/json', ...(token ? { Authorization: `Bearer ${token}` } : {}), ...headers },
    body: body === undefined ? undefined : JSON.stringify(body),
    signal: AbortSignal.timeout(20000),
  })
  // Never print auth responses or tokens in failure diagnostics.
  assert.equal(response.status, status, `${method} ${path}: HTTP ${response.status}, expected ${status}`)
  const data = status === 204 ? undefined : await response.json()
  return { data, headers: response.headers }
}
const login = await request('POST', '/api/v1/auth/login', {
  email: 'baseline-owner@example.com', password: 'Baseline!2026',
})
token = login.data.accessToken
assert.ok(token)
const businesses = (await request('GET', '/api/v1/businesses')).data.content
const business = businesses.find((item) => item.name === '격리 검증 매장')
assert.ok(business?.primaryStoreId, 'Use only the dedicated BaselineE2eTest fixture')
const scope = `/api/v1/businesses/${business.businessId}/stores/${business.primaryStoreId}`
const path = `${scope}/planned-cashflows`
const stamp = randomUUID()
const input = {
  direction: 'OUT', amount: 120000, plannedAt: '2026-10-25', category: 'FIXED_OPEX',
  description: `FE250 fixture ${stamp}`,
  recurrence: { frequency: 'MONTHLY', interval: 1, dayOfMonth: 25, effectiveFrom: '2026-10-01',
    effectiveTo: '2026-12-31', invalidDayPolicy: 'LAST_CALENDAR_DAY' },
}
const key = { 'Idempotency-Key': randomUUID() }
const first = await request('POST', path, input, 201, key)
assert.ok(first.data.plannedId.startsWith('cfe_'))
const itemPath = `${path}/${first.data.plannedId}`
assert.equal(new URL(first.headers.get('Location'), origin).pathname, itemPath)
assert.deepEqual((await request('POST', path, input, 201, key)).data, first.data)
assert.equal((await request('GET', path)).data.filter((row) => row.plannedId === first.data.plannedId).length, 1)
assert.equal((await request('POST', path, { ...input, amount: 120001 }, 409, key)).data.code, 'IDEMPOTENCY_KEY_REUSED')
await request('POST', path, { ...input, amount: 0.5 }, 400, { 'Idempotency-Key': randomUUID() })
await request('POST', path, { ...input, plannedAt: '2026-02-30' }, 400, { 'Idempotency-Key': randomUUID() })
await request('GET', path.replace(business.primaryStoreId, 'str_otherstore'), undefined, 404)
const { recurrence: omitted, ...once } = input
void omitted
const update = await request('PATCH', itemPath, { ...once, amount: 130000 })
assert.equal(update.data.amount, 130000)
assert.ok(update.data.recurrence == null)
assert.equal((await request('GET', itemPath)).data.amount, 130000)
assert.deepEqual((await request('POST', path, input, 201, key)).data, first.data)
await request('DELETE', itemPath, undefined, 204)
await request('GET', itemPath, undefined, 404)
assert.deepEqual((await request('POST', path, input, 201, key)).data, first.data)
assert.ok(!(await request('GET', path)).data.some((row) => row.plannedId === first.data.plannedId))

// Explicitly create a NEW Twin in this disposable fixture to protect historical references.
const originalTwin = (await request('GET', `${scope}/twins/current`)).data
const frozenPath = `${scope}/twins/${originalTwin.twinVersion}`
const frozen = (await request('GET', frozenPath)).data
const retained = (await request('POST', path, once, 201, { 'Idempotency-Key': randomUUID() })).data
const accepted = (await request('POST', `${scope}/twins`, { reason: 'USER_CONFIRMATION' }, 202,
  { 'Idempotency-Key': randomUUID() })).data
const jobPath = `/api/v1/businesses/${business.businessId}/jobs/${accepted.jobId}`
let job
for (let attempt = 0; attempt < 90; attempt++) {
  job = (await request('GET', jobPath)).data
  if (['SUCCEEDED', 'FAILED', 'CANCELED'].includes(job.status)) break
  await delay(1000)
}
assert.equal(job.status, 'SUCCEEDED', 'Explicit Twin copy must finish before testing references')
const referenced = await request('DELETE', `${path}/${retained.plannedId}`, undefined, 409)
assert.equal(referenced.data.code, 'PLANNED_CASHFLOW_REFERENCED')
assert.equal((await request('GET', `${path}/${retained.plannedId}`)).data.excluded, false)
const transactionPath = `${scope}/transactions/${retained.plannedId}`
await request('PATCH', transactionPath, { excluded: true, excludeReason: 'OTHER', applyScope: 'THIS_ONLY' })
assert.equal((await request('GET', `${path}/${retained.plannedId}`)).data.excluded, true)
await request('PATCH', transactionPath, { excluded: false, applyScope: 'THIS_ONLY' })
assert.equal((await request('GET', `${path}/${retained.plannedId}`)).data.excluded, false)
assert.deepEqual((await request('GET', frozenPath)).data, frozen)
console.log('FE250_PUBLIC_SMOKE_PASS: CRUD, replay/conflict, validation, scope, referenced deletion, exclusion/restore, historical Twin preserved')
console.log('This does NOT verify PLANNED inclusion in the 12-month calculation; it is currently unsupported.')
