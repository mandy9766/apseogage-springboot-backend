import { useEffect, useMemo, useRef, useState } from 'react'
import { useMutation, useQueryClient } from '@tanstack/react-query'
import { authFailure, useSession } from '@/features/auth'
import { ApiError } from '@/shared/api'
import { businessApi, type BusinessCreateRequest, type BusinessResponse } from './api'
import { storeApi, type StoreCreateRequest, type StoreCreateResponse } from './storeApi'
import { businessQueryKeys, useSelectedBusiness } from './useBusiness'

interface RegistrationAttempt {
  input: BusinessCreateRequest
  businessKey: string
  businessId: string | null
  storeKey: string
  storeInput: StoreCreateRequest
  /** A 4xx validation response allows correcting the store request without recreating the business. */
  storeRejected?: boolean
}

class StoreNotReadyError extends Error {
  constructor() { super('영업 시작 전 매장은 아직 데이터 연결을 진행할 수 없어요.') }
}

/** PREPARING is a valid public registration state, but AUTH-I01 permits data access only for ACTIVE. */
export function storeOnboardingFailure(error: unknown) {
  return error instanceof StoreNotReadyError ? { message: error.message, fields: {} as Record<string, string> } : authFailure(error)
}

const recoveryKey = (userId: string | null) => `apseogage.store-onboarding.${userId ?? 'anonymous'}`

function readAttempt(userId: string | null): RegistrationAttempt | null {
  try {
    const value = JSON.parse(sessionStorage.getItem(recoveryKey(userId)) ?? 'null') as RegistrationAttempt | null
    if (value?.input && typeof value.input.name === 'string' && typeof value.input.industry === 'string'
      && Number.isSafeInteger(value.input.minimumReserveAmount)
      && typeof value.businessKey === 'string' && typeof value.storeKey === 'string'
      && (value.businessId === null || typeof value.businessId === 'string')
      && typeof value.storeInput?.name === 'string') return value
  } catch { /* Storage may be unavailable; the mounted flow still retains the same attempt. */ }
  return null
}

function persistAttempt(userId: string | null, attempt: RegistrationAttempt | null) {
  try {
    if (attempt) sessionStorage.setItem(recoveryKey(userId), JSON.stringify(attempt))
    else sessionStorage.removeItem(recoveryKey(userId))
  } catch { /* Same-tab retry remains available when storage is blocked. */ }
}

/**
 * BIZ-01 → STORE-01 is a recoverable two-step operation, not a transaction. Save the key/body
 * before each request and the returned business ID before STORE-01. A lost response or reload
 * must replay the original operation, including when Gateway's Financial composition fails.
 */
export function useBusinessOnboarding() {
  const userId = useSession(s => s.user?.userId ?? null)
  const client = useQueryClient()
  const restoredAttempt = useMemo(() => readAttempt(userId), [userId])
  const [attempt, setAttempt] = useState(restoredAttempt)
  const attemptRef = useRef(attempt)
  const ownerRef = useRef(userId)
  const [existingBusiness, setExistingBusiness] = useState<BusinessResponse | null>(null)
  const busy = useRef(false)

  function save(value: RegistrationAttempt | null) {
    persistAttempt(userId, value)
    if ((useSession.getState().user?.userId ?? null) !== userId) return
    attemptRef.current = value
    setAttempt(value)
  }

  function checkSession() {
    if ((useSession.getState().user?.userId ?? null) !== userId) {
      throw new Error('The signed-in account changed during onboarding.')
    }
  }

  async function finish(businessId: string, storeId: string) {
    checkSession()
    const queryKey = businessQueryKeys.list(userId)
    await client.invalidateQueries({ queryKey, refetchType: 'none' })
    const businesses = await client.fetchQuery({ queryKey, queryFn: async ({ signal }) => {
      const result = await businessApi.listAll(signal)
      checkSession()
      return result
    } })
    checkSession()
    if (!businesses.content.some(b => b.businessId === businessId)) {
      throw new Error('The registered business is not present in the current membership list.')
    }
    // STORE's verified primary ID is authoritative even if BIZ-04's membership cache was older.
    client.setQueryData(queryKey, {
      ...businesses,
      content: businesses.content.map(b => b.businessId === businessId ? { ...b, primaryStoreId: storeId } : b),
    })
    await client.invalidateQueries({ queryKey: businessQueryKeys.detail(userId, businessId) })
    await client.invalidateQueries({ queryKey: businessQueryKeys.stores(userId, businessId), refetchType: 'none' })
    checkSession()
    useSelectedBusiness.getState().select(businessId)
  }

  const pick = useMutation({
    retry: false,
    mutationFn: async (businessId: string) => {
      if (busy.current) throw new Error('Onboarding is already in progress.')
      busy.current = true
      try {
        checkSession()
        const stores = await storeApi.list(businessId)
        checkSession()
        client.setQueryData(businessQueryKeys.stores(userId, businessId), stores)
        if (stores.stores.length) {
          const primary = stores.stores.find(s => s.storeId === stores.primaryStoreId && s.isPrimary
            && (s.status === 'ACTIVE' || s.status === 'PREPARING'))
          if (!primary?.storeId) throw new Error('No available primary store was returned.')
          if (primary.status === 'PREPARING') throw new StoreNotReadyError()
          await finish(businessId, primary.storeId)
          return { ready: true as const }
        }
        const business = await businessApi.get(businessId)
        checkSession()
        setExistingBusiness(business)
        return { ready: false as const, business }
      } finally { busy.current = false }
    },
  })

  const register = useMutation({
    retry: false,
    mutationFn: async (input: BusinessCreateRequest) => {
      if (busy.current) throw new Error('Onboarding is already in progress.')
      busy.current = true
      try {
        checkSession()
        let current = attemptRef.current
        if (!current) {
          current = {
            input, businessKey: crypto.randomUUID(), businessId: existingBusiness?.businessId ?? null,
            storeKey: crypto.randomUUID(),
            storeInput: { name: input.name },
          }
          save(current)
        } else if (current.storeRejected) {
          current = { ...current, storeKey: crypto.randomUUID(), storeRejected: false,
            storeInput: { name: input.name } }
          save(current)
        }
        if (!current.businessId) {
          try {
            const business = await businessApi.create(current.input, current.businessKey)
            checkSession()
            if (!business.businessId) throw new Error('No business ID was returned.')
            current = { ...current, businessId: business.businessId }
            save(current)
          } catch (error) {
            // Only definitive input rejection permits changing the original request.
            if (error instanceof ApiError && (error.status === 400 || error.status === 422)) save(null)
            throw error
          }
        }
        let store: StoreCreateResponse
        try {
          store = await storeApi.create(current.businessId!, current.storeInput, current.storeKey)
        } catch (error) {
          if (error instanceof ApiError && error.status === 409 && error.body.code === 'STORE_LIMIT_EXCEEDED') {
            // Another tab may have created the only allowed store after our empty-list check.
            const stores = await storeApi.list(current.businessId!)
            checkSession()
            client.setQueryData(businessQueryKeys.stores(userId, current.businessId!), stores)
            const primary = stores.stores.find(s => s.storeId === stores.primaryStoreId && s.isPrimary)
            if (primary?.status === 'PREPARING') throw new StoreNotReadyError()
            if (primary?.storeId && primary.status === 'ACTIVE') {
              await finish(current.businessId!, primary.storeId)
              save(null)
              return primary
            }
          }
          if (error instanceof ApiError && (error.status === 400 || error.status === 422)) {
            save({ ...current, storeRejected: true })
          }
          throw error
        }
        checkSession()
        if (!store.storeId || store.businessId !== current.businessId || !store.isPrimary
          || (store.status !== 'ACTIVE' && store.status !== 'PREPARING')) {
          throw new Error('No available primary store ID was returned.')
        }
        if (store.status === 'PREPARING') throw new StoreNotReadyError()
        await finish(current.businessId!, store.storeId)
        save(null)
        return store
      } finally { busy.current = false }
    },
  })

  const resetPick = pick.reset
  const resetRegister = register.reset
  useEffect(() => {
    if (ownerRef.current === userId) return
    void client.cancelQueries({ queryKey: businessQueryKeys.list(ownerRef.current) })
    ownerRef.current = userId
    attemptRef.current = restoredAttempt
    setAttempt(restoredAttempt)
    setExistingBusiness(null)
    resetPick()
    resetRegister()
  }, [userId, restoredAttempt, resetPick, resetRegister, client])

  return {
    pick, register, existingBusiness, attempt, restoredAttempt, userId,
    resetSelection: () => { setExistingBusiness(null); pick.reset(); register.reset() },
  }
}
