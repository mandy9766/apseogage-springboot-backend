# integration/ — 외부 연동 (Anti-Corruption Layer)

| | |
|---|---|
| 서비스 | `financial-service` |
| 소유 스키마 | `financial` |
| 요구사항 | FR-DATA-001~018, FR-DATA-020, FR-DATA-021~024 |
| 근거 문서 | `docs/integration/capability-matrix.md` · `field-mapping.md` · `open-issues.md` |

## 이 폴더가 책임지는 것

1. **정규화까지만** 한다. DB 적재는 `transaction/` · `settlement/` · `importfile/` 이 한다.
   그래서 **담당 테이블이 없다.**
2. 외부 제공자의 타입·필드명·오류코드가 이 폴더 밖으로 나가지 않는다.
   나가는 것은 `domain/Normalized*` 뿐이다.
3. **real 과 mock 이 같은 포트를 구현한다** (FR-DATA-015).
   실제 샘플이 나중에 들어와도 정규화 계약이 바뀌지 않게 하는 것이 목적이다.
4. **자금을 움직이는 메서드를 포트에 두지 않는다** (FR-DATA-017).
   제공자에 이체·입금·출금 API 가 있어도 노출하지 않는다 — 문서가 아니라 타입으로 막는다.
5. 계좌번호 원문·apiKey·userKey 는 `SecretText` 안에서만 산다.
   로그·덤프에 나가는 값은 `MaskingRules` 를 거친다 (NFR-006).

## 포트 3종

| 포트 | real | mock | 스위치 |
|---|---|---|---|
| `FinancialAccountPort` | `ssafy/SsafyFinancialAccountAdapter` | `mock/MockFinancialAccountAdapter` | `ADAPTER_FINANCIAL` |
| `PosPort` | `tossplace/TossPlacePosAdapter` (미구현 — OI-001) | `mock/MockPosAdapter` | `ADAPTER_POS` |
| `SettlementImportPort` | `settlementfile/SettlementFileAdapter` | `mock/MockSettlementImportAdapter` | `ADAPTER_SETTLEMENT` |

포트에 속하지 않는 것

- `posfile/StandardPosFileParser` — 표준 POS 파일(`POS_SALES`) 파서.
  POS 연동의 **대체 경로**이고 제공자가 아니므로 Adapter 가 아니다 (FR-DATA-005).
- `seed/SeedDataset` — 12개월 Seed 픽스처. Mock 3종이 공유한다 (FR-DATA-021, FR-DATA-022).

## 레이어

```
domain/          포트 인터페이스 · 정규화 DTO · 마스킹/토큰/금액 규칙. 외부 라이브러리를 모른다
application/     (비어 있음) 수집 유스케이스는 BE-004·BE-005 가 채운다
infrastructure/  제공자별 Adapter · HTTP · 파일 파서 · Seed · 빈 선택
presentation/    (없음) 이 폴더는 외부 API 를 제공하지 않는다
```

## 지금 상태 (2026-09-08 · INF-001)

- SSAFY 금융망 — 문서 근거 + **실호출 검증 완료** (2026-09-09, 8/8 통과 · 연속 2회 동일). 결과는 `docs/integration/capability-matrix.md` §2.5, 증거는 `docs/integration/samples/`
- Toss Place — 접근 수단 미확보. real Adapter 는 기동/호출 시 명확히 실패한다 (OI-001)
- 카드·배달 정산 — 실제 엑셀 샘플 미확보. Mapping Profile 이 비어 있다 (OI-002, OI-003)

> 다른 스키마의 테이블을 직접 조회하지 않는다. 필요하면 Internal REST · Kafka Event · Snapshot Contract 를 쓴다 (CLAUDE.md §6).
