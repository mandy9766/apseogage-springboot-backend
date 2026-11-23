# 사업장별 시연 시드 라우트

작성일: 2026-09-25

Jira: S15P21A308-493 (Sprint 4)

근거 Requirement:
- FR-DATA-021

관련 API:
- 없음 (DS-06·DS-07·DS-08·DS-02·held-card 연결·수집의 기존 경로를 그대로 쓴다)

관련 Event:
- 없음

이전 Spec:
- docs/specs/2026-09-25-restaurant-demo-seed.md
- 운영 적용 기록 docs/verification/2026-09-25-scoped-demo-seed-applied.md (사업장 단위 시드 라우팅 도입)

요구사항과 차이:
- 없음

API 변경 여부:
- 없음

Event Contract 변경 여부:
- 없음

## 목표

운영 공통 `ADAPTER_FINANCIAL=real` 을 유지한 채, **여러 시연 사업장이 각자 다른 시드 폴더**를 쓰게 한다.
로컬카페 역삼점(카페 시드)의 기존 설정은 그대로 두고, 싸피식당 리허설·싸피식당(식당 시드)을 동시에 연결한다.

## 구현 범위

- `DemoSeedRouting` 이 사업장 → 시드 데이터셋 표를 갖는다.
  - 기존 `DEMO_SEED_BUSINESS_IDS`·`DEMO_SEED_VERSION`·`DEMO_SEED_DIRECTORY` 는 의미가 같다 (목록의 사업장들이 그 폴더를 쓴다).
  - 새 `DEMO_SEED_ROUTES` 가 추가 라우트를 받는다: `사업장ID=버전@디렉터리` 를 `;` 로 잇는다.
- `docker-compose.prod.yml`: `DEMO_SEED_ROUTES` 전달, 식당 시드용 읽기 전용 마운트 `/opt/apseogage/demo-seed-routes` (호스트 `DEMO_SEED_ROUTES_HOST_DIRECTORY`, 기본 `./infra/seed`).
- `.env.example`, `docs/runbooks/scoped-demo-seed.md` 에 사용법.

## 제외 범위

- 라우팅을 호출하는 쪽(계좌 목록·1원 인증·수집·보유카드·근거 수집)의 변경 — 모두 사업장 ID 로 묻는다.
- 운영 `.env` 값 변경·재시작 — 배포 후 운영 작업으로 한다.
- 공통 `ADAPTER_FINANCIAL`·`SEED_VERSION` 변경.

## 핵심 설계

- **Fail-closed**: 형식 오류, 사업장 ID 0 이하, 같은 사업장이 두 곳에 등장, 버전·디렉터리 누락, manifest 해시 불일치는 기동을 막는다. 실패한 시드가 real 로 대체되지 않는다.
- 같은 버전 이름이 서로 다른 폴더에 있어도 허용한다. 선택은 사업장 → 경로로 결정된다. `MockFinancialAccountAdapter.forSeed(v)` 는 v 가 그 사업장 데이터셋 버전과 같으면 그 데이터셋을 그대로 쓴다.
- 설정이 모두 비면 비활성(현재와 같다).

## API 영향

없음.

## DB 영향

없음.

## Event 영향

없음.

## 예외 상황

- 라우트에서 빠진 사업장의 MOCK 소스는 기존과 같이 공통 어댑터 경로를 탄다(ADAPTER_FINANCIAL=real 이면 거절). 시연 사업장을 라우트에서 빼지 않는다.

## 테스트 기준

- 기존 3개 설정만 있을 때 동작이 같다 (기존 테스트 통과).
- 기존 사업장(4)과 라우트 사업장이 각자 다른 폴더의 계좌를 받는다. 라우트 밖 사업장은 real 그대로.
- 라우트 사업장의 `forSeed(자기 버전)` 가 자기 데이터셋을 쓴다.
- 기존 설정 없이 라우트만 있어도 켜진다.
- 중복 사업장·형식 오류·누락은 `IllegalArgumentException`.
