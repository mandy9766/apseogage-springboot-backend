-- ─────────────────────────────────────────────────────────────
-- 계좌 개설일을 저장한다 (BE-005 · FR-DATA-002 · OI-029 종결)
--
-- ds.md 는 collectionGaps[].reason 으로 셋을 정의한다 —
-- PROVIDER_LIMIT / CONNECTION_FAILED / NO_SOURCE_DATA.
-- 그중 NO_SOURCE_DATA(계좌 개설 전 구간)를 판정할 근거가 DB 에 없었다.
--
-- 값은 이미 들어오고 있다. 버려지고 있었을 뿐이다.
--
--   SsafyFinancialAccountAdapter : accountCreatedDate → NormalizedAccount.openedAt
--   MockFinancialAccountAdapter  : Seed fixture 의 openedAt
--   FinancialAccountCollectionRepository.insertMissing : 파라미터에 없다 → 버린다
--
-- ── 지금까지 무엇이 틀렸나 ──────────────────────────────────
--
-- DataSourceAssembler.gapsOf 가 [36개월 하한, collection_start_at) 를 통째로
-- PROVIDER_LIMIT 으로 낸다. 계좌가 아직 없던 기간도 거기 들어간다.
--
-- 그래서 화면이 "제공자가 이 기간을 주지 않았다" 고 말하는데 실제로는 계좌가 없었다.
-- 사용자는 제공자나 연결을 의심하게 되고, 고칠 것이 없는 문제를 고치려 든다.
-- ds.md 가 NO_SOURCE_DATA 를 따로 정의해 둔 이유가 이것이다.
--
-- ── DATE 다 ────────────────────────────────────────────────
--
-- 이 프로젝트의 시각 컬럼은 TIMESTAMPTZ 다 (MR 체크포인트 §3). 이 값은 시각이 아니라
-- 달력 날짜다 — 제공자가 yyyyMMdd 만 주고(accountCreatedDate), 쓰는 곳도
-- CollectionGap 의 LocalDate 경계 계산이다. 자정을 붙여 TIMESTAMPTZ 로 만들면
-- 없는 정밀도를 지어내는 것이 되고, KST/UTC 경계에서 하루가 밀린다.
--
-- ── NOT NULL 을 걸지 않는다 ────────────────────────────────
--
-- 기존 행에 넣을 값이 없다. DEFAULT 로 채우면 근거 없는 개설일을 지어내는 것이 되고,
-- 그 값이 그대로 "이 날 전에는 계좌가 없었다" 는 주장이 된다.
--
-- ── 기존 행을 backfill 하지 않는다 ─────────────────────────
--
-- 마이그레이션이 채울 수 있는 값이 DB 안에 없다. 제공자를 불러야 알 수 있는 값이고,
-- 마이그레이션에서 외부를 호출하지 않는다.
--
-- 대신 다음 수집이 채운다. FinancialAccountCollectionRepository.recordOpenedAt 이
-- opened_at IS NULL 인 행에만 쓴다. 덮어쓰지 않는 이유는 개설일이 바뀌지 않는 값이기
-- 때문이다 — 제공자가 다른 값을 주기 시작했다면 그것은 갱신할 사실이 아니라 조사할
-- 사건이다.
--
-- 따라서 NO_SOURCE_DATA 는 이 마이그레이션 직후가 아니라 그 소스를 한 번 더 수집한
-- 뒤부터 나온다. 그 전까지 DS-01 의 gap 은 지금과 같다 (PROVIDER_LIMIT 하나).
--
-- V13·V14·V16·V17 이 전부 같은 방식이다 — 컬럼을 더하고 과거를 지어내지 않는다.

ALTER TABLE financial.financial_account
	ADD COLUMN opened_at DATE;

COMMENT ON COLUMN financial.financial_account.opened_at IS
	'BE-005: 제공자가 준 계좌 개설일 (FR-DATA-002). ds.md collectionGaps 의 NO_SOURCE_DATA 판정 근거다 - 이 날 이전 구간은 제공자 미제공이 아니라 계좌 부재다. NULL은 이 마이그레이션 이전에 만들어진 행이며 backfill 하지 않는다. 다음 수집이 NULL인 행에만 채우고(recordOpenedAt) 덮어쓰지 않는다. 그래서 NO_SOURCE_DATA는 해당 소스를 한 번 더 수집한 뒤부터 나온다. 시각이 아니라 달력 날짜라 DATE다';
