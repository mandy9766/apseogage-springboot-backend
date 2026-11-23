/**
 * 공통 API 클라이언트.
 *
 * 운영에서는 Nginx 가 프론트와 Edge API 를 같은 오리진에서 서빙하므로
 * 절대 URL 을 쓰지 않는다. Base URL 을 번들에 박으면 환경별 이미지가 갈라진다.
 *
 * 보호 API의 Bearer 헤더는 인증 세션에서 전달한다. Cookie 전송만으로 인증됐다고 보지 않는다.
 * 토큰을 이 클라이언트에서 저장하거나 스스로 재발급하지 않는다 — 401 을 만났을 때
 * **다시 시도해도 되는지만** 인증 세션에 물어본다 (`setUnauthorizedRetry`).
 */

export const API_BASE = '/api/v1'

/**
 * 보호 API 에 실을 Access Token 을 내주는 자리. 인증 세션(`features/auth`)이 기동 시 등록한다.
 *
 * `shared` 가 `features` 를 import 하지 않도록 값이 아니라 **함수**를 받는다. 토큰을 여기서
 * 저장하거나 재발급하지 않는다 — 요청 순간에 읽어서 붙이기만 한다. 등록 전(공개 화면)에는
 * 헤더가 없고, 호출자가 직접 `Authorization` 을 넘겼으면 그것을 존중한다.
 */
let accessTokenProvider: () => string | null = () => null

export function setAccessTokenProvider(provider: () => string | null) {
  accessTokenProvider = provider
}

// 로그인·로그아웃 경계만 비교한다. 같은 로그인의 토큰 rotation은 재시도를 허용한다.
let sessionGenerationProvider: () => number = () => 0

export function setSessionGenerationProvider(provider: () => number) {
  sessionGenerationProvider = provider
}

/**
 * 401 을 만났을 때 부를 복구 시도. 인증 세션(`features/auth`)이 기동 시 등록한다.
 *
 * `true` 를 돌려주면 **딱 한 번** 같은 요청을 다시 보낸다 — 그때는 갱신된 토큰이 붙는다.
 * 재발급을 어떻게 할지, 토큰을 어디 둘지는 여기서 모른다. `setAccessTokenProvider` 와
 * 같은 이유로 값이 아니라 **함수**를 받는다 (`shared` 는 `features` 를 import 하지 않는다).
 */
let unauthorizedRetry: (() => Promise<boolean>) | null = null

export function setUnauthorizedRetry(handler: (() => Promise<boolean>) | null) {
  unauthorizedRetry = handler
}

/**
 * 이 요청은 401 이어도 복구를 시도하지 않는다.
 *
 * 재발급 요청 자신에게 쓴다. 재발급이 401 인데 그것을 다시 재발급으로 잡으면 무한 루프다.
 */
export interface AuthRetryInit extends RequestInit {
  skipAuthRetry?: boolean
  /** Optional scoped success decoder; authentication and error handling stay shared. */
  decodeSuccess?: (response: Response) => Promise<unknown>
}

export interface ApiErrorBody {
  code: string
  message: string
  requestId: string
  details?: { field: string; reason: string; value?: unknown }[]
  fieldErrors?: { field: string; reason: string }[]
}

export interface ApiResponse<T> {
  data: T
  status: number
  headers: Headers
}

export class ApiError extends Error {
  // tsconfig 의 erasableSyntaxOnly 때문에 생성자 파라미터 프로퍼티를 쓸 수 없다.
  // 필드를 명시적으로 선언한다.
  readonly status: number
  readonly body: ApiErrorBody

  constructor(status: number, body: ApiErrorBody) {
    super(body.message)
    this.name = 'ApiError'
    this.status = status
    this.body = body
  }
}

function send(path: string, init?: RequestInit): Promise<Response> {
  const headers = new Headers(init?.headers)
  if (init?.body != null && !(init.body instanceof FormData) && !headers.has('Content-Type')) {
    headers.set('Content-Type', 'application/json')
  }
  const token = accessTokenProvider()
  if (token && !headers.has('Authorization')) {
    headers.set('Authorization', `Bearer ${token}`)
  }
  return fetch(`${API_BASE}${path}`, { ...init, credentials: 'include', headers })
}

/**
 * 재발급 한 번으로 풀릴 수 있는 응답인가.
 *
 * - 401: Access Token 만료
 * - 403 `IDENTITY_VERIFICATION_REQUIRED`: 토큰의 본인인증 claim 이 낡았다 — 방금 인증을 마쳤거나
 *   이 기능 배포 전에 발급된 토큰이다. 재발급하면 서버가 DB 를 다시 읽어 claim 을 채운다.
 *   진짜 미인증이면 재발급해도 같은 403 이고, 그때는 그대로 호출자에게 간다 (공통규약 §8.2).
 */
function recoverableByRefresh(status: number, body: unknown): boolean {
  if (status === 401) return true
  return status === 403 && body != null && typeof body === 'object'
    && 'code' in body && body.code === 'IDENTITY_VERIFICATION_REQUIRED'
}

export async function apiFetchResponse<T>(path: string, init?: AuthRetryInit): Promise<ApiResponse<T>> {
  const requestGeneration = sessionGenerationProvider()
  let res = await send(path, init)
  // 오류 본문은 한 번만 읽을 수 있다. 재시도 판정과 오류 변환이 같은 값을 쓴다.
  let raw: unknown = res.ok ? null : await res.json().catch(() => null)

  // 세션이 만료됐거나 claim 이 낡았을 뿐일 수 있다. 복구되면 **한 번만** 다시 보낸다.
  // 호출자가 직접 Authorization 을 넘긴 요청은 그 토큰을 쓰겠다는 뜻이라 건드리지 않는다.
  if (!res.ok && recoverableByRefresh(res.status, raw) && unauthorizedRetry && !init?.skipAuthRetry
    && !new Headers(init?.headers).has('Authorization')
    && requestGeneration === sessionGenerationProvider()) {
    if (await unauthorizedRetry() && requestGeneration === sessionGenerationProvider()) {
      res = await send(path, init)
      raw = res.ok ? null : await res.json().catch(() => null)
    }
  }

  if (!res.ok) {
    const body: ApiErrorBody = raw && typeof raw === 'object'
      && 'code' in raw && typeof raw.code === 'string'
      && 'message' in raw && typeof raw.message === 'string'
      ? {
        ...raw,
        code: raw.code,
        message: raw.message,
        requestId: 'requestId' in raw && typeof raw.requestId === 'string'
          ? raw.requestId : res.headers.get('X-Request-Id') ?? '',
      }
      : {
        code: 'UNKNOWN',
        message: '요청을 처리하지 못했습니다.',
        requestId: res.headers.get('X-Request-Id') ?? '',
      }
    throw new ApiError(res.status, body)
  }

  const data = res.status === 204 ? undefined
    : init?.decodeSuccess ? await init.decodeSuccess(res) : await res.json()
  return { data: data as T, status: res.status, headers: res.headers }
}

export async function apiFetch<T>(path: string, init?: AuthRetryInit): Promise<T> {
  return (await apiFetchResponse<T>(path, init)).data
}
