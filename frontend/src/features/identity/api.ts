import { apiFetch, type components } from '@/shared/api'

/**
 * 연결된 로그인 수단 API 호출 (AUTH-11·12).
 *
 * 타입은 Gateway OpenAPI 에서 생성된 `schema.d.ts` 를 그대로 쓴다. 손으로 DTO 를 만들면
 * contract job 이 잡아내는 드리프트를 여기서 다시 만든다 — `features/auth/api.ts` 와 같은 이유다.
 *
 * 본인인증(AUTH-08·09)과 연결(AUTH-10)도 여기 있다. **키를 번들에 박지 않는다** —
 * `storeId`·`channelKey` 는 AUTH-08 응답이 준다 (CLAUDE.md §9).
 */
type Schemas = components['schemas']

export type IdentitiesResponse = Schemas['IdentitiesResponse']
export type IdentityItem = Schemas['IdentityItem']
export type IdentityUnlinkResponse = Schemas['IdentityUnlinkResponse']
export type Reauth = Schemas['Reauth']
export type VerificationStartResponse = Schemas['IdentityVerificationStartResponse']
export type VerificationResultResponse = Schemas['IdentityVerificationResultResponse']
export type IdentityLinkResponse = Schemas['IdentityLinkResponse']

export type Provider = IdentityItem['provider']

export const PROVIDER_LABELS: Record<Provider, string> = {
  LOCAL: '이메일',
  KAKAO: '카카오',
  TOSS: '토스',
}

export const identityApi = {
  /** AUTH-11. 해제된 수단은 목록에서 사라지므로 돌아오는 항목은 모두 `ACTIVE` 다. */
  list: (signal?: AbortSignal) => apiFetch<IdentitiesResponse>('/auth/identities', { signal }),

  /**
   * AUTH-12. `DELETE` 지만 재인증 본문이 있다 — 재인증 없이는 `401 REAUTH_REQUIRED` 다.
   * 마지막 남은 수단은 서버가 `409 LAST_IDENTITY_NOT_REMOVABLE` 로 막는다.
   */
  unlink: (authIdentityId: string, reauth: Reauth) =>
    apiFetch<IdentityUnlinkResponse>(`/auth/identities/${encodeURIComponent(authIdentityId)}`, {
      method: 'DELETE',
      body: JSON.stringify({ reauth }),
    }),

  /**
   * AUTH-15 가입 전 본인인증 시작. **토큰이 필요 없다** — 아직 계정이 없다.
   * 본문도 없다: 목적은 경로가 `SIGNUP` 으로 고정한다.
   */
  startSignupVerification: (idempotencyKey: string) =>
    apiFetch<VerificationStartResponse>('/auth/signup-verifications', {
      method: 'POST',
      headers: { 'Idempotency-Key': idempotencyKey },
    }),

  /**
   * AUTH-16 가입 전 검증. 이 CI 로 이미 가입한 계정이 있으면 `linkCandidate` 에 담겨 온다 —
   * 오류가 아니다. 화면이 "이미 가입된 계정" 으로 안내한다.
   */
  verifySignup: (identityVerificationId: string) =>
    apiFetch<VerificationResultResponse>(
      `/auth/signup-verifications/${encodeURIComponent(identityVerificationId)}/verify`,
      { method: 'POST' },
    ),

  /**
   * AUTH-08 본인인증 시작. 서버가 `identityVerificationId` 를 만들고 SDK 에 넘길
   * `storeId`·`channelKey` 를 함께 준다. 같은 키로 다시 부르면 기존 건을 돌려준다.
   */
  startVerification: (idempotencyKey: string) =>
    apiFetch<VerificationStartResponse>('/auth/identity-verifications', {
      method: 'POST',
      body: JSON.stringify({ purpose: 'ACCOUNT_LINK' }),
      headers: { 'Idempotency-Key': idempotencyKey },
    }),

  /**
   * AUTH-09 서버 검증. **판정은 여기서 난다** — SDK 가 성공을 돌려줘도 이것을 거쳐야 한다.
   * 실패·취소·만료는 오류 응답이고, 200 이면 항상 `VERIFIED` 다.
   */
  verify: (identityVerificationId: string) =>
    apiFetch<VerificationResultResponse>(
      `/auth/identity-verifications/${encodeURIComponent(identityVerificationId)}/verify`,
      { method: 'POST' },
    ),

  /**
   * AUTH-10 계정 연결. `consent` 가 false 면 서버가 `422 CONSENT_REQUIRED` 로 거절한다 —
   * 화면이 동의를 대신 눌러주지 않는다 (FR-AUTH-009).
   */
  link: (
    body: { identityVerificationId: string; targetUserId: string; consent: boolean },
    idempotencyKey: string,
  ) =>
    apiFetch<IdentityLinkResponse>('/auth/identities/link', {
      method: 'POST',
      body: JSON.stringify(body),
      headers: { 'Idempotency-Key': idempotencyKey },
    }),
}
