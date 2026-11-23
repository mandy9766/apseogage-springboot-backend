import { afterEach, describe, expect, it } from 'vitest'
import { SESSION_STORAGE_KEY, useSession } from '../session'

const tokens = {
  accessToken: 'access-jwt',
  refreshToken: 'refresh-opaque',
  user: { userId: 'usr_01JAV7K3M2Q8XZPWY4RTBCDEFG', email: 'owner@example.com', nickname: '김사장' },
}

afterEach(() => {
  useSession.getState().clear()
  localStorage.clear()
  sessionStorage.clear()
})

describe('세션 저장', () => {
  it('"로그인 상태 유지"를 켜면 localStorage 에, 끄면 sessionStorage 에 refreshToken 만 남긴다', () => {
    useSession.getState().signIn(tokens, true)
    const kept = JSON.parse(localStorage.getItem(SESSION_STORAGE_KEY)!)
    expect(kept).toEqual({ refreshToken: 'refresh-opaque', user: tokens.user })
    expect(localStorage.getItem(SESSION_STORAGE_KEY)).not.toContain('access-jwt')
    expect(sessionStorage.getItem(SESSION_STORAGE_KEY)).toBeNull()

    useSession.getState().signIn(tokens, false)
    expect(sessionStorage.getItem(SESSION_STORAGE_KEY)).toContain('refresh-opaque')
    // 다른 쪽을 지운다 — 옛 세션이 되살아나지 않게.
    expect(localStorage.getItem(SESSION_STORAGE_KEY)).toBeNull()
  })

  it('accessToken 은 메모리에만 있고 clear 는 두 저장소를 모두 비운다', () => {
    useSession.getState().signIn(tokens, true)
    expect(useSession.getState().accessToken).toBe('access-jwt')

    useSession.getState().clear()

    expect(useSession.getState()).toMatchObject({ accessToken: null, refreshToken: null, user: null })
    expect(localStorage.getItem(SESSION_STORAGE_KEY)).toBeNull()
    expect(sessionStorage.getItem(SESSION_STORAGE_KEY)).toBeNull()
  })

  it('저장소가 막혀도 메모리 세션은 설정된다', () => {
    const original = Storage.prototype.setItem
    Storage.prototype.setItem = () => {
      throw new DOMException('blocked', 'SecurityError')
    }
    try {
      expect(() => useSession.getState().signIn(tokens, true)).not.toThrow()
      expect(useSession.getState().user?.nickname).toBe('김사장')
    } finally {
      Storage.prototype.setItem = original
    }
  })
})
