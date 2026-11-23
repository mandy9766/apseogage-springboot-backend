# AI 요약·챗봇 시연 강화 (월·연 요약, 계획·알림·상권 답변, 말로 하는 시뮬레이션)

작성일: 2026-09-26

Jira: S15P21A308-493 (Sprint 4)

근거 Requirement:
- FR-AI-005 (Optimization·Simulation Tool 반환값만 금융 결과로 사용)
- FR-AI-010 (AI 는 잔액·이자·Cash Gap 을 직접 계산·수정하지 않는다)
- FR-AI-016 (AI에게 물어보기 — 매출·비용·순현금흐름·정산·저장 계획 질문)
- FR-AI-017 (외부 상권 데이터 — 제공 기관·지역·기간·갱신 시점 표시)
- FR-AI-018 (출처·근거 수치 표시)
- FR-AI-020 (조회·설명 전용 — 거래·계정·활성 시나리오를 직접 변경하지 않는다)
- FR-AI-022 (요약 리포트 — Twin 확정값 근거, 불일치 시 폐기)

관련 API:
- AI-15 진단 요약 (`GET …/diagnostics/summary`) — 기간 모드 추가
- AI-10~13 질의응답 (`POST …/ai/questions`) — 답변에 계산 결과 그래프 추가
- 상권 적재 트리거·사업장 상권 프로필 (Internal)

관련 Event:
- 없음

이전 Spec:
- docs/specs/2026-09-08-diagnostics-summary-ai.md
- docs/specs/2026-09-09-chatbot-answer-orchestration.md
- docs/specs/2026-09-16-commercial-area-external-source.md

요구사항과 차이:
- OQ-065 — 요약 리포트 탭에 1년 요약을 둔다 (FR-AI-022 는 "이번 달" 요약). 사용자 결정.

API 변경 여부:
- 있음 (필드·파라미터 추가만, 기존 필드 변경 없음)

Event Contract 변경 여부:
- 없음

## 목표

2026-09-26 리허설: 챗봇이 백엔드 숫자를 읽어 주기만 해 "와" 가 없다. 요약 리포트·돈 흐름에 AI 요약이 없다.
서울 상권 탭은 켜져 있지만 항상 자료 없음이다. 시연(9/28) 전에 아래를 넣는다.

## 구현 범위

### A. 돈 흐름 월별 AI 요약 (Financial·Frontend)
- AI-15 요약을 **(store, twinVersion, month)** 단위로 서버에 캐시한다 (같은 Twin 버전이면 같은 요약, 새 버전이면 새로 만든다). 실패(UNAVAILABLE)는 캐시하지 않는다.
- 돈 흐름 탭의 달 제목 아래에 요약을 다시 붙인다. 쿼리 키에 twinVersion, `staleTime: Infinity`, 이전 달 내용 유지, 고정 높이 스켈레톤 — 달을 바꿔도 깜빡이지 않는다.

### B. 요약 리포트 1년 AI 요약 (Financial·AI·Frontend)
- AI-15 에 `period=YEAR` (기본 MONTH) 추가. 분석 기간 12개월 합계·월평균·최고/최저 달·순현금흐름을 metrics 로 만들고 새 purpose `DIAGNOSTICS_YEAR_SUMMARY` 로 서술한다.
- 같은 검증(모든 수치 대조, 불일치 시 폐기·수치만 표시), 같은 캐시(store, twinVersion, YEAR).
- 요약 리포트 "최근 1년 현금흐름 요약" 아래에 붙인다.

### C. 챗봇 답변 강화 (Simulation·AI·Frontend)
1. 계획 결과 도구가 이미 가져오는 `riskVerdict`·월별 월말 잔액을 답변 수치로 쓴다 — "가장 빠듯한 달", "위험 판정".
2. **알림 조회 도구** (`ALERT_READ`, 읽기 전용): 최근 알림(유형·날짜·평소 대비 변화·비교 기준)으로 "어제 매출 왜 줄었어?" 에 답한다. 알림 데이터는 Notification Internal REST 로 읽는다 (스키마 직접 조회 금지).
3. 계획 결과를 인용한 답변에 **결과 화면 링크**(resultId)를 붙인다.
4. `SALES_*` 는 계좌 입금 기준 매출이다 — 라벨을 "매출(입금 기준)" 으로, POS 매출이 있으면 별도 수치로.

### D. 서울 상권 (Simulation·Infra)
- `SEOUL_OPEN_DATA_API_KEY` 를 운영 compose 로 simulation-service 에 전달한다 (값은 운영 `.env` 에만, Git 에 넣지 않는다).
- 적재 트리거: Internal `POST /internal/commercial-area/loads` (분기 지정). 기존 `SeoulCommercialAreaLoader` 매핑을 쓴다.
  API 호출이 막히면 같은 컬럼의 서울시 CSV(점포·추정매출, cp949)를 같은 매핑으로 적재하는 경로를 둔다 (운영 1회 적재용 스크립트).
- 시연 사업장 상권 프로필: 행정동 **역삼1동**·업종 **한식음식점** 을 기존 Internal `PUT /internal/businesses/{id}/commercial-profile` 로 설정 (운영 작업).
- 자료가 없는 사업장은 `/ai/context` 가 외부 자료 이용 불가로 알려 상권 탭이 거짓으로 켜지지 않는다.

### E. 말로 하는 시뮬레이션 + 그래프 (Simulation·AI·Frontend)
- 새 도구 `WHAT_IF_SIMULATE` (계산 전용): 질문("12월에 알바 한 명 더 뽑으면?")에서 AI 가 **카드 초안**(제목·월 금액·방향·시작 월·기간)을 구조화한다 (기존 카드 구조화 AI-I03 재사용).
  백엔드는 현재 Twin 기준 **기본 예상 vs 카드 반영** 12개월을 엔진(미리보기와 같은 계산)으로 **저장 없이** 계산한다.
- 답변: 최저 잔액·그 시점·최소 유지 잔액 대비·1년 뒤 잔액 차이를 수치로, 월별 월말 잔액 두 선(기본/계획)을 **그래프 데이터**로 돌려준다. 문장은 AI 가 쓰고 모든 수치는 엔진 값으로 검증한다.
- 금액·시점이 질문에서 확정되지 않으면 되묻는다 (추정 금액을 만들지 않는다). 카드 프리셋 기본 금액을 쓰는 경우 답변에 "기본값 ○○원 기준" 을 밝힌다.
- 답변 아래 **"이 계획으로 시뮬레이션 열기"** 버튼 — 시뮬레이션 화면으로 이동해 사용자가 직접 저장한다 (FR-AI-020, 챗봇이 저장하지 않는다).
- 프론트: 답변 카드에 두 선 그래프(기본 예상 / 이 계획) + 최소 유지 잔액 선.

## 제외 범위

- 챗봇이 시나리오·카드를 저장·활성화하는 것 (FR-AI-020).
- 최적화 Job 을 챗봇에서 실행하는 것.
- 대화 저장 (FR-AI-021).
- 상권 자료의 정기 갱신 스케줄러.

## 핵심 설계

- 숫자는 전부 백엔드·엔진. AI 는 의도·카드 초안 구조화·문장만 (FR-AI-005/010). 검증 실패 시 문장 폐기·수치/그래프만.
- E 의 계산은 미리보기와 같은 엔진 경로, DB 쓰기 없음. 1 질문 1 Twin 스냅샷.
- 캐시 키에 twinVersion 을 넣어 오래된 요약이 새 Twin 에 붙지 않는다.
- API 키는 코드·로그·응답에 남기지 않는다.

## API 영향

- AI-15: `period` 쿼리(MONTH|YEAR) 추가, 응답 필드 동일.
- AI 질의응답 응답: `chart`(선택: series[{key,label,points[{month,value}]}], reserveLine) · `actions`(선택: [{type:"OPEN_SIMULATION", payload}]) · 결과 링크 추가. 기존 필드 유지.
- `/ai/context`: 상권 자료 유무 반영.
- Internal: 상권 적재 트리거.

## DB 영향

- 요약 캐시 저장소 (Redis 또는 financial 스키마 테이블 — 구현 시 결정, 새 테이블이면 Flyway 번호 전 브랜치 확인).
  - **결정 (A·B 구현, 2026-09-26): financial 스키마 테이블 `financial.diagnostics_summary_cache` — Financial V42.**
    Redis 가 아닌 이유: `NFR-019` 가 Redis 용도를 Session·인가·Token·멱등성·단기 Job·Dedup 으로 제한하고
    `redis-cache` Skill 도 목록 밖 용도를 막는다. 인스턴스 메모리 캐시는 인스턴스마다 LLM 을 다시 불러 쓰지 않는다.
  - 키: (business_id, store_id, twin_version_no, period, summary_month — YEAR 는 NULL), `UNIQUE NULLS NOT DISTINCT`.
    값: AI-15 응답 JSON. `VERIFIED`·`DISCARDED` 만 저장, `UNAVAILABLE` 은 저장하지 않는다.
  - 만료 시각 대신 Twin 버전이 무효화한다 — 쓸 때 같은 매장의 이전 버전 행을 지운다. 캐시이므로 비워도 업무 데이터 손실이 없다.
  - V42 는 2026-09-26 기준 원격·로컬 전 브랜치의 최대 번호(V41) 다음이다.
- 상권 테이블(V24)에 데이터 적재, 시연 사업장 프로필 1행.

## Event 영향

없음.

## 예외 상황

- LLM 장애·한도: 요약·답변 문장 없이 수치(와 그래프)만.
- 상권 API 실패: CSV 경로. 자료 없음: 이용 불가 안내.
- 카드 초안 구조화 실패·모호: 되묻기.
- 엔진 계산 불가(Twin 미준비): "분석을 먼저 완료해 주세요".

## 테스트 기준

- A: 같은 Twin·달 두 번 호출 시 LLM 1회, 새 Twin 이면 새로 생성, 실패 미캐시. 프론트 깜빡임 없음(이전 데이터 유지).
- B: YEAR metrics·검증·폐기 경로.
- C: 위험 판정·가장 빠듯한 달 수치, 알림 도구, 결과 링크, 매출 라벨.
- D: 트리거 적재·CSV 적재 매핑, 프로필 없음/있음, context 플래그.
- E: 카드 초안 → 저장 없이 계산 (DB 행 수 불변), 수치·그래프 일치, 되묻기, 링크 버튼, 검증 실패 시 문장 폐기.
- 각 서비스 전체 테스트, 프론트 전체, AI(Python) 테스트.
