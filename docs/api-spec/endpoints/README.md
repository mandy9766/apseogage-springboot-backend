# API 카테고리 목록

> 기준 버전: v1.5 · 24개 카테고리 · 등록 140건 · 비폐기 120건 · DEPRECATED 20건
>
> **2026-09-14 (BE-033, 팀 확인 대기)**: `OPT-01`·`OPT-03`을 `DEPRECATED`로 전환했다(대체: `CARD-06`·`CARD-07`). `OPT-02`는 유지한다.
>
> **2026-09-18 (S15P21A308-250)**: 각 파일 상단 API 등록 행을 재집계했다. SCH 네 건은 사용자 승인으로 TX-06~09에 대체된다. 비폐기는 READY/REVIEW/구현됨 등을 합친 등록 수이며 승인·구현 완료 수가 아니다.

| 카테고리 | 파일 | 등록 | 비폐기 | DEPRECATED |
| --- | --- | ---: | ---: | ---: |
| AI·설명 API | [ai.md](ai.md) | 15 | 7 | 8 |
| 알림 API | [alt.md](alt.md) | 7 | 7 | 0 |
| 인증 API | [auth.md](auth.md) | 16 | 16 | 0 |
| 사업장 API | [biz.md](biz.md) | 4 | 4 | 0 |
| 백테스트 API | [bt.md](bt.md) | 2 | 2 | 0 |
| 카드·편집기 API | [card.md](card.md) | 10 | 10 | 0 |
| 대시보드 API | [dash.md](dash.md) | 1 | 1 | 0 |
| 데이터 소스 API | [ds.md](ds.md) | 8 | 8 | 0 |
| 보유 카드 API | [held-card.md](held-card.md) | 5 | 5 | 0 |
| Import API | [imp.md](imp.md) | 3 | 3 | 0 |
| 비동기 Job API | [job.md](job.md) | 4 | 4 | 0 |
| 개선안 탐색 API | [opt.md](opt.md) | 3 | 1 | 2 |
| POS 연결 API | [pos.md](pos.md) | 8 | 4 | 4 |
| 반복 거래 API | [rec.md](rec.md) | 3 | 3 | 0 |
| 결과·생명주기 API | [res.md](res.md) | 6 | 6 | 0 |
| 예정 현금흐름 API (구형) | [sch.md](sch.md) | 4 | 0 | 4 |
| 시나리오 API | [scn.md](scn.md) | 6 | 6 | 0 |
| 정산·대사 API | [set.md](set.md) | 4 | 4 | 0 |
| 시뮬레이션 API | [sim.md](sim.md) | 5 | 3 | 2 |
| 매장 API | [store.md](store.md) | 5 | 5 | 0 |
| 동기화 API | [sync.md](sync.md) | 1 | 1 | 0 |
| 시스템 API | [sys.md](sys.md) | 1 | 1 | 0 |
| Financial Twin API | [twin.md](twin.md) | 8 | 8 | 0 |
| 거래·분류 API | [tx.md](tx.md) | 11 | 11 | 0 |
| **합계** |  | **140** | **120** | **20** |

> 2026-09-17 (S15P21A308-265 / BE-014): `TX-10` 을 더하면서 `tx.md` 행을 실제 등록 행수에 맞췄다(8 → 10).
> `S15P21A308-242`(BE-011)가 `TX-06~09` 를 더하며 4 → 8 로 올렸는데 그 시점의 실제 행은 9 였다 — 이 행은 그 전부터 1건 적게 적혀 있었다.
> 당시에는 일부 행만 수정해 합계 불일치가 남았다. 현재 수치는 위 2026-09-18 재집계를 따른다.

## 상태 원칙

- `REVIEW`: 요구사항·프로토타입을 반영했으며 FE·BE·AI·DB 담당자 합의 전 상태다.
- `READY`: 담당자 합의와 계약 검증이 끝난 뒤 MR에서 변경한다.
- `DEPRECATED`: 신규 구현·호출 금지. ID는 추적을 위해 삭제하거나 재사용하지 않는다.

> 2026-09-21 / S15P21A308-320·AI-007: 사용자 승인 일반 거래 분류 제안 TX-11 추가(등록 +1, 비폐기 +1). 런타임 완료와 문서 승인은 별도 기록한다.
