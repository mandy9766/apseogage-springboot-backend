import type { components, operations } from './schema'

// Compile-only guards: tsc must reject a return to JsonNode implementation metadata
// or loss of the actual public success statuses. No runtime import or UI behavior.
type Assert<T extends true> = T
type Equal<A, B> = (<T>() => T extends A ? 1 : 2) extends
  (<T>() => T extends B ? 1 : 2) ? true : false

type Create = operations['addCard']['requestBody']['content']['application/json']
type Created = operations['addCard']['responses'][201]['content']['application/json']
type Accepted = operations['operatingProfile']['responses'][202]['content']['application/json']
type Deleted = operations['deleteCard']['responses'][204]
type Preset = components['schemas']['CardPreset']

export type CardPublicContractChecks = [
  Assert<Equal<Create['kind'], 'DECISION' | 'SHOCK'>>,
  Assert<Equal<Created['cardId'], string>>,
  Assert<Equal<Accepted['jobId'], string>>,
  Assert<Equal<Deleted['content'], undefined>>,
  Assert<Equal<Preset['directInputSchema']['defaultValue'], null>>,
  Assert<Equal<Preset['scheduleSchema']['runDurationMonths']['min'], number>>,
  Assert<Equal<components['schemas']['CardOperatingProfileResult']['optimizationId'], string | undefined>>,
]
