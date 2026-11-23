# API 명세

> 2026-09-09 연결 보완: 과거 최대 3년(36개월) 수집, 실제 제공 범위·누락 표시, POS 코드 방향 교정, 보유 카드 계약 차단 및 연결 시연/오류 복구는 [연결 기준](connection-flow-review.md)을 함께 적용한다. 12개월 화면·전망·Seed와 구분하며 HTTP REVIEW는 유지한다.

> 최신 참고본: `앞서가게 프로토타입 (오프라인).html` (2026-09-08). [최종 추가 반영 기준](../PROTOTYPE_FINAL_ALIGNMENT.md)을 함께 적용한다. v6 계산 정책은 유지하며 인라인 금액 편집·배치 메모·Preview 표시를 보완했다.

기본 예상·공헌이익·나비효과 변경은 [계산 API 보완안](financial-calculation.md)을 함께 확인한다. 기존 API ID는 유지하며 v6의 선택형 효과 추천 `CARD-10`을 추가했다. 보완 필드와 이행 방식은 담당자 합의 전 `REVIEW`다.

이 디렉터리는 프로젝트 API 계약의 **Git 기준 원본(Source of Truth)** 이다.
Notion과 자동으로 연결하거나 생성하지 않으며, 개발 중 계약이 바뀌면 관련 Markdown을 코드와 함께 수정한다.

## 읽는 순서

2026-09-17 BE-020 승인 후속의 TWIN-04/07/08, FIN-I29/31, SIM-I06/07은
[승인 가정·기본 예상 연결 계약](baseline-completion.md)을 함께 읽는다. 실제 Gateway 성공 본문은
DTO 자체이며 `data` envelope가 아니다. 저장·계산 상태를 구분하고 REVIEW를 유지한다.
실제 HTTP/Kafka·브라우저 검증 범위는 [후속 검증 기록](../reviews/2026-09-17-baseline-completion-verification.md)에 별도로 남긴다.

1. [현재 상태](../CURRENT_STATE.md)에서 기준 버전과 제외 범위를 확인한다.
2. [요구사항 정본](../requirements/README.md)에서 작업 영역의 FR·NFR·BR을 확인한다.
3. [API 공통 규약](common.md)을 읽는다.
4. [카테고리 목록](endpoints/README.md)에서 작업 대상 파일을 찾는다.
5. 대상 API의 요청·응답·오류 계약과 상태를 확인한다.
6. 새 API를 추가할 때는 [엔드포인트 템플릿](templates/endpoint.md)을 복사한다.
7. Codex·Claude 등 에이전트를 사용할 때는 [에이전트 규칙](AGENT_RULES.md)을 함께 적용한다.

## 디렉터리 구성

```text
docs/api-spec/
├── README.md                  # 전체 안내와 수정 절차
├── common.md                  # 인증, 오류, 날짜, 금액 등 공통 계약
├── AGENT_RULES.md             # Codex·Claude 공통 작업 규칙
├── TEAM_AGENT_SETUP.md        # 팀원에게 공유할 에이전트 설정 안내
├── templates/
│   └── endpoint.md            # API 상세 명세 작성 템플릿
├── endpoints/                 # 사용자용 API 등록 140건 (폐기 이력 포함)
│   ├── README.md              # 24개 카테고리 목차
│   ├── auth.md
│   ├── biz.md
│   └── ...
└── internal/                  # 서비스 간 계약 (Internal REST)
    ├── README.md              # 네 개 경계와 ID 체계
    ├── auth.md                # Gateway → Auth (골격)
    ├── financial.md           # Simulation → Financial
    ├── notification.md        # Gateway → Notification (NOTI-I01~03 READY 계약, 411 / BE-045; 구현·검증 별도)
    └── ai.md                  # 소유 서비스 → AI Service
```

`endpoints/`는 클라이언트가 소비하는 계약이고 `internal/`은 서비스끼리만 부른다.
**인증 방식과 개수 체계가 달라** 나눠 둔다 — 자세한 이유는 [internal/README.md](internal/README.md).

## 상태 값

| 상태 | 의미 |
| --- | --- |
| `DRAFT` | 계약을 작성 중이며 구현 기준으로 사용할 수 없음 |
| `REVIEW` | 관련 담당자 검토 중 |
| `READY` | 구현·연동 기준으로 합의됨 |
| `DEPRECATED` | 새 사용을 중단하며 대체 API 또는 종료 일정을 명시해야 함 |

v1.5에서 이관·보완한 API는 우선 `REVIEW` 상태다. 필수 항목이 모두 작성되고 FE·BE·AI·DB 담당자 합의가 끝난 `READY` API만 신규 구현과 연동의 최종 기준으로 사용한다.
`DRAFT`, `REVIEW`, `DEPRECATED`, `작성 필요`, `—`, `{placeholder}`가 남은 항목은 신규 구현 계약으로 사용하지 않는다.
`DEPRECATED` 항목은 기존 소비자의 전환을 위한 과거 계약과 종료 정보로만 참고한다.

## 수정 원칙

1. API 계약 변경과 해당 구현 변경은 가능하면 같은 브랜치와 Merge Request에서 처리한다.
2. 요청·응답 필드, 상태 코드, 오류 코드를 코드만 보고 임의로 추가하지 않는다.
3. 이미 공유된 API ID는 재사용하거나 다른 의미로 바꾸지 않는다.
4. API를 제거할 때는 행을 삭제하지 말고 `DEPRECATED`로 표시한 뒤 대체 API와 종료 일정을 적는다.
5. 공통 규칙이 바뀌면 `common.md`와 영향을 받는 모든 카테고리 파일을 함께 확인한다.
6. 명세와 구현이 충돌하면 한쪽을 조용히 맞추지 말고 Merge Request에 충돌 내용을 기록한다.
7. 승인된 API를 추가하거나 제거하면 카테고리 목차도 같은 변경에서 갱신한다. 2026-09-18 HC-01~05 추가 후: 24개 카테고리·등록 140개·비폐기 120개·DEPRECATED 20개. 보유 카드 상세 설계는 사용자 승인되었으며 HTTP REVIEW는 유지한다. 비폐기는 구현 완료 수가 아니다.
   - 2026-09-17 (S15P21A308-265 / BE-014): `TX-10` 추가와 함께 수치를 다시 세었다. 직전 값 128·112 는 `endpoints/` 의 실제 등록 행(131)보다 3건 적었다 — 어느 시점에 세 건이 수치 갱신 없이 들어왔고 그 차이가 `S15P21A308-242`(BE-011) 이후에도 남아 있었다. 132 = 실제 131 + `TX-10` 1 이고 116 = 132 − DEPRECATED 16 이다.

## v1.5 핵심 결정

- 2026-09-18 사용자 승인: 예정 수입·지출은 TX-06~09를 사용한다. SCH-01~04는 DEPRECATED이며 별칭 경로를 추가하지 않는다. 사용자 예정 저장과 12개월 계산 반영은 별개이고 현재 계산 미연동 한계는 [TX 계약](endpoints/tx.md)에 명시한다.

- v6 변경은 [프로토타입 반영 기준](../PROTOTYPE_V6_ALIGNMENT.md)과 [v6 공통 계약](prototype-v6.md)을 우선 확인한다.
- 카드 선택 시 직접 금액을 입력하고, 지출 나비효과의 `%`는 `BASELINE_OPERATING_EXPENSE`를 기준으로 한다.
- 운영 유형은 `KEEP_RESERVE`(지키기형), `MAX_REVENUE`(최고 매출형)이며 과거 3종 Enum은 신규 요청에서 사용하지 않는다.
- `CARD-10`은 선택 가능한 효과 이름·근거만 추천하고 금액·비율·기간은 사용자가 확정한다.

- 카드 실행 시점은 `scheduleMode + executionMonths/allowedMonths`로 표현하며 비연속 월을 허용한다.
- ACTIVE 계획은 신규 확정 데이터 반영 시 자동 재평가한다.
- SAVED 계획은 목록 조회만으로 재평가하지 않고 사용자가 열거나 요청할 때 `RES-04`로 재평가한다.
- 자연어 카드 구조화 `AI-01~05`와 역산 `SIM-04~05`는 `DEPRECATED`다.
- Webhook 기반 구형 POS 연결 `POS-01~04`는 `DEPRECATED`이며, 서비스 코드 확인과 사용자 확정을 분리한 `POS-05~08`을 사용한다.
- 사업용 계좌는 `DS-07 → DS-08 → DS-02` 순서로 소유 확인을 완료한 뒤 연결한다.
- 비밀번호 재설정 `AUTH-13~14`를 추가했다. AI 질의응답은 `AI-14`(질의 가능 범위 조회) → `AI-11`(질문 전송, 동기)이며 대화를 서버에 저장하지 않는다. `AI-10`·`AI-12`·`AI-13`은 `DEPRECATED`다.
- AI 질문은 동기 응답이며 Job 을 만들지 않는다. 대화 내역을 서버에 저장하지 않으므로 대화 목록·복원·삭제 API 가 없고 `새 대화`는 화면 Context 초기화다 (FR-AI-021, BR-044).
- **2026-09-14 (BE-033, 팀 확인 대기)**: 자동 배치 후보 탐색의 접수를 `CARD-06`으로 일원화하고 `OPT-01`(접수)·`OPT-03`(선택 Plan 반영)을 `DEPRECATED`로 전환했다. 대체는 각각 `CARD-06`·`CARD-07`이다. `OPT-02`(탐색 결과 조회)는 **유지**하며 `CARD-06`이 `202`로 접수한 Job의 결과 조회처로 쓴다. `CARD-06`은 탐색공간 `N`에 따라 `200`(동기 전수 탐색) 또는 `202`(Job)로 응답하는 하이브리드다.

## Merge Request 확인 목록

- [ ] `common.md`와 대상 카테고리 명세를 읽었다.
- [ ] 메서드, 경로, 인증, 요청, 응답, 오류 계약이 모두 기재됐다.
- [ ] 예시 JSON이 실제 계약과 일치한다.
- [ ] 프런트엔드·백엔드·AI 등 소비자에게 영향을 주는 변경을 설명했다.
- [ ] 관련 테스트 또는 계약 검증을 갱신했다.
- [ ] 새 API라면 `endpoints/README.md`의 개수와 링크를 확인했다.

> 2026-09-21 / S15P21A308-320·AI-007: 사용자 승인 일반 거래 분류 제안 TX-11 추가(등록 +1, 비폐기 +1). 런타임 완료와 문서 승인은 별도 기록한다.
