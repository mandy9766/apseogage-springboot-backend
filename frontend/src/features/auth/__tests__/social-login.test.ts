import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import {
  readSocialCallback,
  socialBlockedReason,
  socialFailure,
  startSocialLogin,
} from '../useSocialLogin'
import { SOCIAL_PROVIDERS, defaultRedirectUri, isSocialCallbackPath, socialEnabled } from '../socialProviders'
import { ApiError } from '@/shared/api'

/**
 * 소셜 로그인 (S15P21A308-335 · FR-AUTH-001 · FR-AUTH-010).
 *
 * Spec: docs/specs/2026-09-14-social-login-screens-fe001-2.md
 *
 * 설정은 빌드 환경변수라 테스트에서 값을 직접 채운다. 실제 `.env` 에 의존하면
 * 개발자 머신마다 결과가 갈린다.
 */

const KAKAO = SOCIAL_PROVIDERS.KAKAO
const original = { kakao: { ...KAKAO } }

function configureKakao() {
  KAKAO.authorizeUri = 'https://kauth.kakao.com/oauth/authorize'
  KAKAO.clientId = 'kakao-client-id'
  KAKAO.redirectUri = 'http://localhost:5173/oauth/callback'
}

/** 설정이 비어 있는 제공자 상태 */
function clearKakao() {
  KAKAO.authorizeUri = ''
  KAKAO.clientId = ''
  KAKAO.redirectUri = ''
}

beforeEach(() => {
  sessionStorage.clear()
  configureKakao()
})

afterEach(() => {
  Object.assign(KAKAO, original.kakao)
  vi.unstubAllGlobals()
  vi.restoreAllMocks()
})

describe('제공자 활성 판정', () => {
  it('설정이 갖춰진 제공자만 시작할 수 있다', () => {
    expect(socialEnabled('KAKAO')).toBe(true)
    clearKakao()
    expect(socialEnabled('KAKAO')).toBe(false)
  })

  // S15P21A308-436. 설정이 비면 버튼이 조용히 죽는 게 아니라 사유를 말해야 한다.
  it('설정이 빈 제공자는 사유와 함께 막힌다', () => {
    expect(socialBlockedReason('KAKAO')).toBeNull()
    clearKakao()
    expect(socialBlockedReason('KAKAO')).toBe('카카오 로그인은 준비 중이에요.')
  })

  it('설정을 채우면 같은 코드가 그 제공자를 켠다', () => {
    clearKakao()
    KAKAO.authorizeUri = 'https://example.test/authorize'
    KAKAO.clientId = 'kakao-client-id'
    KAKAO.redirectUri = 'http://localhost:5173/oauth/callback'
    expect(socialBlockedReason('KAKAO')).toBeNull()
  })

  // S15P21A308-436. 오리진을 빌드 변수로 박으면 배포 이미지에서 빈 값이 구워져
  // (`frontend/.env` 는 .gitignore 대상) 카카오 버튼이 조용히 비활성이 된다.
  // 환경변수가 채워져 있으면 그 값이 이기므로 SOCIAL_PROVIDERS 로는 확인할 수 없다
  // (개발자 머신의 `.env` 마다 결과가 갈린다). 기본값 자체를 본다.
  it('redirectUri 기본값은 지금 오리진에서 만든다 — 로컬·배포가 같은 번들이다', () => {
    expect(defaultRedirectUri).toBe(`${location.origin}/oauth/callback`)
  })

  it('콜백 경로는 설정된 redirectUri 에서 알아낸다', () => {
    expect(isSocialCallbackPath('/oauth/callback')).toBe(true)
    expect(isSocialCallbackPath('/')).toBe(false)
  })
})

describe('로그인 시작', () => {
  it('제공자 인증 페이지로 보내고 state 를 남긴다', () => {
    const assign = vi.fn()
    vi.stubGlobal('location', { ...window.location, assign, pathname: '/', search: '' })

    expect(startSocialLogin('KAKAO')).toBeNull()

    const url = new URL(assign.mock.calls[0]![0] as string)
    expect(url.origin + url.pathname).toBe('https://kauth.kakao.com/oauth/authorize')
    expect(url.searchParams.get('response_type')).toBe('code')
    expect(url.searchParams.get('client_id')).toBe('kakao-client-id')
    expect(url.searchParams.get('redirect_uri')).toBe('http://localhost:5173/oauth/callback')

    const saved = JSON.parse(sessionStorage.getItem('apseogage.social.pending')!)
    expect(saved.provider).toBe('KAKAO')
    expect(saved.state).toBe(url.searchParams.get('state'))
  })

  it('설정이 없는 제공자는 시작하지 않는다', () => {
    const assign = vi.fn()
    vi.stubGlobal('location', { ...window.location, assign })

    clearKakao()
    expect(startSocialLogin('KAKAO')).toBe('카카오 로그인은 준비 중이에요.')

    expect(assign).not.toHaveBeenCalled()
  })

  it('저장소가 막혀 있으면 시작하지 않는다 — state 를 대조할 수 없으면 CSRF 방어가 없다', () => {
    const assign = vi.fn()
    vi.stubGlobal('location', { ...window.location, assign })
    vi.spyOn(window, 'sessionStorage', 'get').mockImplementation(() => {
      throw new Error('blocked')
    })

    expect(startSocialLogin('KAKAO')).toContain('저장소가 막혀')
    expect(assign).not.toHaveBeenCalled()
  })
})

describe('콜백 해석', () => {
  function pend(state: string) {
    sessionStorage.setItem('apseogage.social.pending', JSON.stringify({
      provider: 'KAKAO', state, redirectUri: 'http://localhost:5173/oauth/callback',
    }))
  }

  it('state 가 맞으면 인가 코드를 넘겨준다', () => {
    pend('st-1')
    expect(readSocialCallback('?code=AC_1&state=st-1')).toEqual({
      kind: 'code', provider: 'KAKAO', code: 'AC_1', redirectUri: 'http://localhost:5173/oauth/callback',
    })
  })

  it('한 번 쓴 state 는 지워진다 — 같은 콜백을 두 번 처리하지 않는다', () => {
    pend('st-1')
    expect(readSocialCallback('?code=AC_1&state=st-1').kind).toBe('code')
    expect(sessionStorage.getItem('apseogage.social.pending')).toBeNull()
    expect(readSocialCallback('?code=AC_1&state=st-1').kind).toBe('rejected')
  })

  it('state 가 다르면 거절한다 (CSRF)', () => {
    pend('st-1')
    expect(readSocialCallback('?code=AC_1&state=공격자')).toEqual({
      kind: 'rejected', message: '로그인을 처음부터 다시 해주세요.',
    })
  })

  it('나간 적이 없는데 코드가 오면 거절한다', () => {
    expect(readSocialCallback('?code=AC_1&state=st-1').kind).toBe('rejected')
  })

  it('사용자 취소는 오류가 아니다', () => {
    pend('st-1')
    expect(readSocialCallback('?error=access_denied&state=st-1')).toEqual({ kind: 'cancelled' })
  })

  it('error 와 code 가 함께 오면 error 를 우선한다 — 실패를 성공으로 보지 않는다', () => {
    pend('st-1')
    expect(readSocialCallback('?error=server_error&code=AC_1&state=st-1').kind).toBe('rejected')
  })

  it('코드도 오류도 없으면 처리할 것이 없다', () => {
    expect(readSocialCallback('')).toEqual({ kind: 'none' })
  })
})

describe('실패 안내', () => {
  function apiError(status: number, code: string, message = '서버 문구') {
    return new ApiError(status, { code, message, requestId: 'req-1' })
  }

  it('제공자 장애는 재시도를 권하지 않고 다른 로그인 방식을 안내한다', () => {
    const failure = socialFailure(apiError(502, 'SOCIAL_PROVIDER_UNAVAILABLE'), 'KAKAO')
    expect(failure.retryable).toBe(false)
    expect(failure.message).toContain('이메일로 로그인')
  })

  it('인가 코드 실패는 다시 시도할 수 있다', () => {
    const failure = socialFailure(apiError(401, 'SOCIAL_AUTH_FAILED'), 'KAKAO')
    expect(failure.retryable).toBe(true)
    expect(failure.message).toContain('카카오')
  })

  it('알 수 없는 오류는 잠시 후 다시 시도로 뭉갠다', () => {
    expect(socialFailure(new Error('network'), 'KAKAO'))
      .toEqual({ message: '잠시 후 다시 시도해 주세요.', retryable: true })
  })
})
