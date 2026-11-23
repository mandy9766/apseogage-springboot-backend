import { afterEach, describe, expect, it, vi } from 'vitest'
import * as client from './client'

afterEach(() => vi.unstubAllGlobals())

function reply(response: Response) {
  const fetchMock = vi.fn().mockResolvedValue(response)
  vi.stubGlobal('fetch', fetchMock)
  return fetchMock
}

describe('공개 API 전송', () => {
  it.each(['object', 'headers', 'tuples'] as const)('%s 헤더의 인증·버전·멱등키를 보존한다', async (shape) => {
    const entries = {
      Authorization: 'Bearer test-access',
      'If-Match': '"7"',
      'Idempotency-Key': '86cb1665-0256-4d01-b9bc-e661506bfb9e',
    }
    const headers = shape === 'headers' ? new Headers(entries) : shape === 'tuples' ? Object.entries(entries) : entries
    const fetchMock = reply(Response.json({ scenarioVersion: 8 }))
    const signal = new AbortController().signal
    await expect(client.apiFetch('/cards/test', { method: 'PATCH', body: '{}', headers, signal }))
      .resolves.toEqual({ scenarioVersion: 8 })
    const [url, init] = fetchMock.mock.calls[0]!
    expect(url).toBe('/api/v1/cards/test')
    expect(init).toMatchObject({ method: 'PATCH', body: '{}', signal, credentials: 'include' })
    const sent = new Headers(init.headers)
    for (const [key, value] of Object.entries(entries)) expect(sent.get(key)).toBe(value)
    expect(sent.get('Content-Type')).toBe('application/json')
  })

  it('서버의 ETag·Location·추적 ID와 생성 상태를 본문과 함께 반환한다', async () => {
    reply(Response.json({ cardId: 'card_1' }, { status: 201, headers: {
      ETag: '"8"', Location: '/api/v1/cards/card_1', 'X-Request-Id': 'req-created',
    } }))
    const result = await client.apiFetchResponse<{ cardId: string }>('/cards', { method: 'POST', body: '{}' })
    expect(result.data).toEqual({ cardId: 'card_1' })
    expect(result.status).toBe(201)
    expect(result.headers.get('ETag')).toBe('"8"')
    expect(result.headers.get('Location')).toBe('/api/v1/cards/card_1')
    expect(result.headers.get('X-Request-Id')).toBe('req-created')
  })

  it('204 삭제 성공은 JSON 파싱 없이 반환한다', async () => {
    const response = new Response(null, { status: 204 })
    const parse = vi.spyOn(response, 'json')
    reply(response)
    await expect(client.apiFetch<void>('/cards/card_1', { method: 'DELETE' })).resolves.toBeUndefined()
    expect(parse).not.toHaveBeenCalled()
  })

  it.each([409, 422])('%s 오류의 필드 사유를 유지하고 쓰기를 반복하지 않는다', async (status) => {
    const body = { code: status === 409 ? 'VERSION_CONFLICT' : 'INCOMPLETE_CARD_EXISTS',
      message: '입력 내용을 확인해주세요.', requestId: 'req-failure',
      details: [{ field: 'effects[0].value', reason: '필수값 누락', value: null }] }
    const fetchMock = reply(Response.json(body, { status }))
    await expect(client.apiFetch('/cards/card_1', { method: 'PATCH', body: '{}' }))
      .rejects.toMatchObject({ name: 'ApiError', status, body })
    expect(fetchMock).toHaveBeenCalledTimes(1)
  })

  it.each(['<html>upstream failed</html>', 'null', '{"code":42}'])('잘못된 오류 본문은 안전한 기본 오류와 추적 ID로 처리한다: %s', async (body) => {
    reply(new Response(body, { status: 502, headers: { 'X-Request-Id': 'req-gateway' } }))
    await expect(client.apiFetch('/cards')).rejects.toMatchObject({ status: 502, body: {
      code: 'UNKNOWN', message: '요청을 처리하지 못했습니다.', requestId: 'req-gateway',
    } })
  })

  it.each([new TypeError('Network failed'), new DOMException('Aborted', 'AbortError')])('연결 실패·취소를 성공이나 자동 재시도로 바꾸지 않는다', async (failure) => {
    const fetchMock = vi.fn().mockRejectedValue(failure)
    vi.stubGlobal('fetch', fetchMock)
    await expect(client.apiFetch('/cards', { method: 'POST', body: '{}' })).rejects.toBe(failure)
    expect(fetchMock).toHaveBeenCalledTimes(1)
  })
})
