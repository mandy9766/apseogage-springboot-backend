/**
 * PortOne 브라우저 SDK 경계 (AUTH-08 과 AUTH-09 사이).
 *
 * **키를 번들에 박지 않는다.** `storeId`·`channelKey` 는 AUTH-08 응답이 준다 (CLAUDE.md §9).
 * 이 모듈은 그 값을 받아 인증 창을 띄우고, 사용자가 끝냈는지/취소했는지만 돌려준다.
 * **판정은 서버(AUTH-09)가 한다** — SDK 가 성공이라고 해도 그것으로 인증된 것으로 보지 않는다.
 *
 * 별도 파일인 이유는 테스트다. 실제 SDK 는 휴대폰 번호를 사람이 입력해야 해 자동화할 수
 * 없으므로, 화면은 이 타입만 알고 테스트는 `setIdentityVerifier` 로 갈아끼운다.
 */

export interface VerificationRequest {
  identityVerificationId: string
  storeId: string
  channelKey: string
}

/**
 * 인증 창의 결과.
 *
 * `done` 은 "사용자가 절차를 끝냈다"는 뜻일 뿐 **인증 성공이 아니다.** 성공 여부는
 * AUTH-09 가 PortOne 서버에 물어 판정한다.
 */
export type VerificationOutcome =
  | { done: true }
  | { done: false; reason: 'CANCELLED' | 'FAILED'; message?: string }

export type IdentityVerifier = (request: VerificationRequest) => Promise<VerificationOutcome>

const SDK_URL = 'https://cdn.portone.io/v2/browser-sdk.js'

interface PortOneSdk {
  requestIdentityVerification: (params: {
    storeId: string
    channelKey: string
    identityVerificationId: string
  }) => Promise<{ code?: string; message?: string } | undefined>
}

let loading: Promise<PortOneSdk> | null = null

/** SDK 를 한 번만 로드한다. 이미 붙어 있으면 그대로 쓴다. */
function loadSdk(): Promise<PortOneSdk> {
  const existing = (window as unknown as { PortOne?: PortOneSdk }).PortOne
  if (existing) return Promise.resolve(existing)
  loading ??= new Promise<PortOneSdk>((resolve, reject) => {
    const script = document.createElement('script')
    script.src = SDK_URL
    script.async = true
    script.onload = () => {
      const sdk = (window as unknown as { PortOne?: PortOneSdk }).PortOne
      if (sdk) resolve(sdk)
      else reject(new Error('PortOne SDK 를 불러왔지만 전역이 없다'))
    }
    script.onerror = () => {
      loading = null // 다음 시도가 다시 붙을 수 있게 한다
      reject(new Error('PortOne SDK 를 불러오지 못했다'))
    }
    document.head.appendChild(script)
  })
  return loading
}

/**
 * 실제 SDK 를 쓰는 기본 구현.
 *
 * PortOne V2 는 실패를 예외가 아니라 응답의 {@code code} 로 알린다. 사용자가 창을 닫은
 * 경우도 여기로 온다 — 취소를 성공으로 보지 않으려면 이 값을 봐야 한다.
 */
export const browserIdentityVerifier: IdentityVerifier = async (request) => {
  const sdk = await loadSdk()
  const result = await sdk.requestIdentityVerification({
    storeId: request.storeId,
    channelKey: request.channelKey,
    identityVerificationId: request.identityVerificationId,
  })
  if (result?.code) {
    const cancelled = result.code === 'CANCEL' || result.code === 'USER_CANCEL'
    return { done: false, reason: cancelled ? 'CANCELLED' : 'FAILED', message: result.message }
  }
  return { done: true }
}

let verifier: IdentityVerifier = browserIdentityVerifier

/** 테스트가 SDK 를 갈아끼우는 자리. 운영 코드에서 부르지 않는다. */
export function setIdentityVerifier(next: IdentityVerifier) {
  verifier = next
}

export function requestIdentityVerification(request: VerificationRequest) {
  return verifier(request)
}
