import { apiFetch, type components } from '@/shared/api'

type Schemas = components['schemas']
export type StoreCreateRequest = Schemas['StoreCreateRequest']
export type StoreCreateResponse = Schemas['StoreCreateResponse']
export type StoreListResponse = Schemas['StoreListResponse']

export const storeApi = {
  /** STORE-02 defaults to ACTIVE,PREPARING. Closed stores cannot start onboarding. */
  list: (businessId: string) => apiFetch<StoreListResponse>(`/businesses/${businessId}/stores`),
  create: (businessId: string, body: StoreCreateRequest, idempotencyKey: string) =>
    apiFetch<StoreCreateResponse>(`/businesses/${businessId}/stores`, {
      method: 'POST',
      body: JSON.stringify(body),
      headers: { 'Idempotency-Key': idempotencyKey },
    }),
}
