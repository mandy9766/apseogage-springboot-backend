import { useEffect, useRef } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { ApiError } from '@/shared/api'
import { authFailure, useSession } from '@/features/auth'
import { getSessionGeneration } from '@/features/auth/session'
import {
  identityApi,
  type IdentitiesResponse,
  type IdentityItem,
  type IdentityLinkResponse,
  type VerificationResultResponse,
} from './api'
import { requestIdentityVerification } from './portone'

const KEY = ['auth', 'identities']

/** AUTH-11 연결된 로그인 수단 조회 (FR-AUTH-011). */
export function useIdentities() {
  const userId = useSession(s => s.user?.userId ?? null)
  const queryClient = useQueryClient()
  useEffect(() => useSession.subscribe((state, previous) => {
    if (state.user?.userId !== previous.user?.userId) {
      void queryClient.cancelQueries({ queryKey: KEY })
      queryClient.removeQueries({ queryKey: KEY })
    }
  }), [queryClient])
  return useQuery({
    queryKey: [...KEY, userId],
    queryFn: ({ signal }) => identityApi.list(signal),
    enabled: userId !== null,
  })
}

export interface UnlinkInput {
  authIdentityId: string
  /** 현재 비밀번호. 값은 이 요청에만 쓰이고 어디에도 남기지 않는다 (NFR-008). */
  password: string
}

/**
 * AUTH-12 로그인 수단 해제.
 *
 * 성공하면 목록만 다시 읽는다. **세션을 임의로 끊지 않는다** — 응답에 새 토큰이 없고
 * (AUTH-10 과 다르다) 지금 쓰는 수단을 해제했을 때 세션이 어떻게 되는지 계약이 정하지
 * 않았다. 정해지지 않은 것을 화면이 먼저 결정하지 않는다.
 */
export function useUnlinkIdentity() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: ({ authIdentityId, password }: UnlinkInput) =>
      identityApi.unlink(authIdentityId, { type: 'PASSWORD', password }),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: KEY }),
  })
}

/**
 * 이 수단을 해제할 수 있는가. **화면 안내일 뿐 판정은 서버가 한다** — 여기서 막지 못한
 * 경우도 서버가 409·401 로 거절한다.
 *
 * @param identities 현재 연결된 수단 전체
 */
export function unlinkBlockedReason(identities: readonly IdentityItem[]): string | null {
  // 마지막 하나를 떼면 들어올 방법이 없어진다 (AUTH-12 · LAST_IDENTITY_NOT_REMOVABLE).
  if (identities.length <= 1) return '마지막 로그인 수단이라 해제할 수 없어요.'
  // 재인증을 비밀번호로 한다. 비밀번호가 없는 계정은 그 방법을 쓸 수 없다.
  if (!identities.some((i) => i.provider === 'LOCAL')) {
    return '해제하려면 비밀번호 확인이 필요해요. 먼저 이메일 로그인을 연결해 주세요.'
  }
  return null
}

/** 본인인증 줄의 표시값. 인증 *일시*는 AUTH-11 이 주지 않으므로 날짜를 지어내지 않는다. */
export function verificationLabel(data: IdentitiesResponse | undefined): {
  value: string
  tone: 'ok' | undefined
  note: string
} {
  if (!data) return { value: '', tone: undefined, note: '불러오는 중이에요.' }
  return data.identityVerified
    ? { value: '확인됨', tone: 'ok', note: '휴대폰 본인인증을 마쳤어요.' }
    : { value: '미완료', tone: undefined, note: '아직 본인인증을 하지 않았어요.' }
}

/** 사용자가 인증 창을 닫았다. 오류가 아니라 "안 하기로 했다"이므로 화면이 구분해 다룬다. */
export class VerificationCancelled extends Error {
  constructor() {
    super('본인인증을 취소했어요.')
    this.name = 'VerificationCancelled'
  }
}

/**
 * 본인인증 (AUTH-08 → SDK → AUTH-09).
 *
 * 세 단계를 한 mutation 으로 묶는다. 사용자에게는 "본인인증 한 번"이고, 중간에서 멈추면
 * 다시 처음부터가 맞다 — 서버가 만든 `identityVerificationId` 는 10분 뒤 만료된다.
 *
 * **판정은 AUTH-09 가 한다.** SDK 가 성공을 돌려줘도 그것만으로 인증된 것으로 보지 않는다.
 * 취소는 서버를 부르지 않고 끝낸다.
 */
export function useIdentityVerification() {
  const key = useRef<string | null>(null)
  return useMutation({
    mutationFn: async (): Promise<VerificationResultResponse> => {
      key.current ??= crypto.randomUUID()
      let started
      try {
        started = await identityApi.startVerification(key.current)
      } catch (error) {
        if (error instanceof ApiError && error.status < 500) key.current = null
        throw error
      }
      // 발급이 끝났으면 이 시도는 소비됐다. 다음 시도는 새 인증 건이다.
      key.current = null

      const outcome = await requestIdentityVerification({
        identityVerificationId: started.identityVerificationId,
        storeId: started.storeId,
        channelKey: started.channelKey,
      })
      if (!outcome.done) {
        if (outcome.reason === 'CANCELLED') throw new VerificationCancelled()
        throw new Error(outcome.message || '본인인증을 마치지 못했어요.')
      }
      return identityApi.verify(started.identityVerificationId)
    },
  })
}

export interface LinkInput {
  identityVerificationId: string
  targetUserId: string
}

/**
 * 계정 연결 (AUTH-10). **동의는 사용자가 누른 뒤에만 부른다** — 화면이 `consent: true` 를
 * 대신 만들지 않는다 (FR-AUTH-009). 서버도 `422 CONSENT_REQUIRED` 로 한 번 더 막는다.
 *
 * 성공하면 대상 계정 기준으로 토큰이 재발급되고 기존 세션은 끊긴다. 계약이 그렇게 정해
 * 두었으므로(해제와 다르다) 새 토큰으로 세션을 교체한다.
 */
export function useLinkIdentity() {
  const queryClient = useQueryClient()
  const signIn = useSession((s) => s.signIn)
  const key = useRef<string | null>(null)
  return useMutation({
    mutationFn: async (input: LinkInput): Promise<IdentityLinkResponse> => {
      key.current ??= crypto.randomUUID()
      const source = useSession.getState()
      const generation = getSessionGeneration()
      try {
        const linked = await identityApi.link({ ...input, consent: true }, key.current)
        key.current = null
        if (!source.user || getSessionGeneration() !== generation) {
          throw new Error('로그인 계정이 변경되었습니다. 다시 확인해 주세요.')
        }
        // AUTH-10 provides only the target userId; never attach the source profile to it.
        signIn({
          accessToken: linked.accessToken,
          refreshToken: linked.refreshToken,
          user: { userId: linked.userId, email: null, nickname: '' },
        }, source.keep)
        return linked
      } catch (error) {
        if (error instanceof ApiError && error.status < 500) key.current = null
        throw error
      }
    },
    onSuccess: () => queryClient.invalidateQueries({ queryKey: KEY }),
  })
}

/**
 * 가입 전 본인인증 (AUTH-15 → SDK → AUTH-16).
 *
 * {@link useIdentityVerification} 과 흐름은 같고 **토큰이 없다.** 결과는 가입 폼이 들고 있다가
 * `AUTH-02` 본문의 `identityVerificationId` 로 보낸다 — 인증과 가입이 한 화면에서 이어진다.
 */
export function useSignupVerification() {
  const key = useRef<string | null>(null)
  return useMutation({
    mutationFn: async (): Promise<VerificationResultResponse> => {
      key.current ??= crypto.randomUUID()
      let started
      try {
        started = await identityApi.startSignupVerification(key.current)
      } catch (error) {
        if (error instanceof ApiError && error.status < 500) key.current = null
        throw error
      }
      key.current = null

      const outcome = await requestIdentityVerification({
        identityVerificationId: started.identityVerificationId,
        storeId: started.storeId,
        channelKey: started.channelKey,
      })
      if (!outcome.done) {
        if (outcome.reason === 'CANCELLED') throw new VerificationCancelled()
        throw new Error(outcome.message || '본인인증을 마치지 못했어요.')
      }
      return identityApi.verifySignup(started.identityVerificationId)
    },
  })
}

/** 연결 절차 유효 시각(10분)이 지났는가. 지나면 본인인증부터 다시 해야 한다. */
export function linkExpired(result: VerificationResultResponse, now = new Date()): boolean {
  if (!result.linkExpiresAt) return false
  return new Date(result.linkExpiresAt).getTime() <= now.getTime()
}

/**
 * 본인인증 실패를 화면 문구로 바꾼다.
 *
 * `authFailure` 만 쓰면 안 된다 — 그것은 `ApiError` 가 아닌 것을 전부 "잠시 후 다시"로
 * 뭉갠다. SDK 가 준 실패 사유와 사용자의 취소는 서버 오류와 다른 정보라 살려서 보여준다.
 */
export function verificationFailureMessage(error: unknown): string | null {
  if (!error) return null
  if (error instanceof ApiError) return authFailure(error).message || '본인인증을 마치지 못했어요.'
  if (error instanceof Error && error.message) return error.message
  return '본인인증을 마치지 못했어요.'
}
