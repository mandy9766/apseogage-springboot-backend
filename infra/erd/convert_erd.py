#!/usr/bin/env python3
"""ERD export(MySQL 형식) → PostgreSQL DDL 변환.

새 ERD 버전이 나와도 이 스크립트를 다시 돌리면 된다.
손으로 고치면 다음 버전에 재적용할 수 없다.

사용:
    python infra/erd/convert_erd.py "docs/ERD.sql"

산출:
    infra/erd/out/V1__init_core.sql
    infra/erd/out/V1__init_financial.sql
    infra/erd/out/V1__init_simulation.sql
    infra/erd/out/V1__init_notification.sql
    infra/erd/out/report.txt          변환 리포트 · 수동 확인 필요 항목
"""

from __future__ import annotations

import re
import sys
from collections import OrderedDict
from pathlib import Path

# ─────────────────────────────────────────────────────────────
# 설정 — 새 ERD 버전에서 테이블이 추가되면 여기에 넣는다
# ─────────────────────────────────────────────────────────────

SCHEMA_MAP: dict[str, str] = {
    # core — Auth Service (v53: Edge API 에서 이관, NFR-011)
    "APP_USER": "core",
    "USER_IDENTITY": "core",
    "BUSINESS": "core",
    "BUSINESS_MEMBER": "core",
    # STORE — BUSINESS 와 같은 테넌시 모델이다.
    # business_id 는 권한 경계, store_id 는 분석 단위 (기획서 §77).
    # Ownership 판정 근거 데이터를 Auth 가 소유하므로 core 가 소유한다.
    # 다른 스키마는 store_id 를 FK 없이 값으로만 들고 간다 (business_id 와 같은 패턴).
    "STORE": "core",
    "AUDIT_LOG": "core",  # 결정: Auth 소유. Financial 은 Internal REST 로 기록
    # financial — Financial Service
    "FINANCIAL_ACCOUNT": "financial",
    "LOAN_ACCOUNT": "financial",
    "DATA_SOURCE": "financial",
    # POS 연결 세션. data_source_id 를 참조하므로 DATA_SOURCE 와 같은 스키마여야 한다.
    "POS_LINK_SESSION": "financial",
    "SYNC_JOB": "financial",
    "SOURCE_RECORD": "financial",
    "CASH_FLOW_EVENT": "financial",
    "CLASSIFICATION_RULE": "financial",
    "RECURRING_PATTERN": "financial",
    "RECURRING_PATTERN_EVENT": "financial",
    "POS_DAILY_SALES": "financial",
    "SETTLEMENT_EXPECTATION": "financial",
    "SETTLEMENT_MATCH": "financial",
    "IMPORT_FILE": "financial",
    "FINANCIAL_TWIN": "financial",
    "FINANCIAL_TWIN_VERSION": "financial",
    "FINANCIAL_TWIN_CASH_FLOW": "financial",
    "FINANCIAL_TWIN_PATTERN": "financial",
    "FINANCIAL_TWIN_ASSUMPTION": "financial",
    "ANOMALY_DETECTION": "financial",
    "ANOMALY_DETECTION_POLICY": "financial",
    # simulation — Simulation Service
    "SCENARIO": "simulation",
    "SCENARIO_VERSION": "simulation",
    "SCENARIO_ACTION": "simulation",
    "SEARCH_POLICY": "simulation",
    "SIMULATION_JOB": "simulation",
    "SIMULATION_RUN": "simulation",
    "SIMULATION_RESULT": "simulation",
    "SIMULATION_TIMELINE": "simulation",
    "BACKTEST_RUN": "simulation",
    "BACKTEST_TIMELINE": "simulation",
    "AI_STRUCTURING_SESSION": "simulation",  # AI 는 DB 접근 금지 → Scenario 소유
    # notification — Notification Service
    "ALERT": "notification",
    "ALERT_IMPACT": "notification",
    "NOTIFICATION_PREFERENCE": "notification",
}

# 구조 결정으로 ERD 원본을 쓰지 않는 테이블 (아래 EXTRA_DDL 이 대체한다)
REPLACED: set[str] = {
    "LOCAL_CREDENTIAL",   # → core.auth_identity 로 통합
    "SOCIAL_ACCOUNT",     # → core.auth_identity 로 통합
    "OUTBOX_EVENT",       # → financial / simulation 으로 분리
    "PROCESSED_EVENT",    # → simulation / notification 으로 분리
}

SCHEMAS = ["core", "financial", "simulation", "notification"]

# `_id` 로 끝나지만 FK 가 아닌 컬럼 — 외부 식별자 · 상관관계 ID
NOT_FK = {
    "request_id",
    "target_id",
    "source_event_id",
    "external_account_id",
    "external_loan_id",
    "external_record_id",
    # 새 ERD: external_org_id 가 external_merchant_id 로 바뀌었다
    "external_merchant_id",
    "matched_merchant_id",       # Toss merchantId 문자열. 내부 PK 가 아니다
    "installation_event_id",     # Toss Webhook eventId 문자열
    "verification_request_id",
}

# 컬럼명과 테이블명이 다른 경우의 매핑.
# 스키마가 다르면 infer_fks 가 알아서 생략한다 — 여기서 거르지 않는다.
COLUMN_ALIAS = {
    "user_id": "APP_USER",
    "app_user_id": "APP_USER",
    "created_by_user_id": "APP_USER",
    "owner_user_id": "APP_USER",
    "uploaded_by_user_id": "APP_USER",
    "requested_by_user_id": "APP_USER",
    "business_id": "BUSINESS",
    "store_id": "STORE",
    "twin_version_id": "FINANCIAL_TWIN_VERSION",
    "base_twin_version_id": "FINANCIAL_TWIN_VERSION",
    "actual_cash_flow_event_id": "CASH_FLOW_EVENT",
    "source_cash_flow_event_id": "CASH_FLOW_EVENT",
    "source_recurring_pattern_id": "RECURRING_PATTERN",
    "baseline_run_id": "SIMULATION_RUN",
}

TYPE_MAP = {
    "TIMESTAMP": "TIMESTAMPTZ",   # 전 구간 KST. TIMESTAMP 는 타임존을 버린다
    "DATETIME": "TIMESTAMPTZ",
    "TINYINT(1)": "BOOLEAN",
    "TEXT": "TEXT",
}

# ─────────────────────────────────────────────────────────────
# 멱등성 UNIQUE — ERD 에 없지만 요구사항이 강제한다
#
# NFR-003  외부 거래·파일 행·Job 요청이 중복 반영되지 않아야 한다
# 애플리케이션 코드만으로 막으면 동시 요청에서 샌다. DB 제약이 최종 방어선이다.
# ─────────────────────────────────────────────────────────────

UNIQUE_CONSTRAINTS: dict[str, list[tuple[str, list[str], str]]] = {
    "core": [
        ("uq_business_member", ["business_id", "user_id"],
         "같은 사용자를 같은 사업장에 두 번 넣지 않는다"),
    ],
    "financial": [
        # ── 새 ERD(STORE 도입)가 주석으로 명시한 제약 ──
        ("uq_financial_twin_store", ["store_id"],
         "기획서 §77 Store 1:1 Financial Twin. 한 매장에 Twin 은 하나다"),
        ("uq_pos_daily_sales_store", ["store_id", "sales_date", "payment_method"],
         "매장·일자·결제수단당 매출 1행. 같은 날 두 번 수집해도 중복되지 않는다"),
        ("uq_data_source_merchant", ["provider", "external_merchant_id"],
         "같은 Toss merchantId 가 두 STORE 에 연결되지 않는다"),
        ("uq_source_record_external", ["data_source_id", "external_record_id"],
         "NFR-003 같은 소스의 같은 원본 거래는 한 번만 저장한다"),
        ("uq_import_file_hash", ["business_id", "file_hash"],
         "FR-DATA-011 동일 파일을 두 번 업로드해도 건수·합계가 늘지 않는다"),
        ("uq_sync_job_idempotency", ["idempotency_key"],
         "FR-JOB-006 동일 idempotency key 는 중복 실행하지 않는다"),
        ("uq_financial_account_external", ["data_source_id", "external_account_id"],
         "같은 연결에서 같은 계좌가 중복 생성되지 않는다"),
        ("uq_loan_account_external", ["data_source_id", "external_loan_id"],
         "같은 연결에서 같은 대출이 중복 생성되지 않는다"),
    ],
    "simulation": [
        ("uq_simulation_job_idempotency", ["idempotency_key"],
         "FR-JOB-006 재요청 시 기존 Job 을 반환한다"),
    ],
    "notification": [
        ("uq_alert_dedup", ["business_id", "dedup_key"],
         "FR-ALERT-005 같은 원인·데이터 버전의 중복 알림을 억제한다"),
    ],
}

# UNIQUE 를 붙일 테이블 (제약 이름 → 테이블)
UNIQUE_TABLE = {
    "uq_source_record_external": "source_record",
    "uq_import_file_hash": "import_file",
    "uq_sync_job_idempotency": "sync_job",
    "uq_financial_account_external": "financial_account",
    "uq_loan_account_external": "loan_account",
    "uq_simulation_job_idempotency": "simulation_job",
    "uq_alert_dedup": "alert",
    "uq_business_member": "business_member",
    "uq_financial_twin_store": "financial_twin",
    "uq_pos_daily_sales_store": "pos_daily_sales",
    "uq_data_source_merchant": "data_source",
}

# ─────────────────────────────────────────────────────────────
# 부분 UNIQUE 인덱스
#
# "대표는 하나" 는 CONSTRAINT 로 표현할 수 없다.
# UNIQUE(business_id, is_primary) 는 is_primary=false 인 행까지 하나로 묶어버린다.
# PostgreSQL 부분 인덱스(WHERE 절)를 써야 한다.
#
# (인덱스명, 스키마, 테이블, 컬럼들, WHERE, 근거)
# ─────────────────────────────────────────────────────────────
PARTIAL_UNIQUE: list[tuple[str, str, str, list[str], str, str]] = [
    ("uq_business_primary_per_owner", "core", "business", ["owner_user_id"],
     "is_primary", "FR-AUTH-005 사용자당 대표 사업장 1개"),
    ("uq_store_primary_per_business", "core", "store", ["business_id"],
     "is_primary", "기획서 §77 사업장당 대표 매장 1개"),
]

# ─────────────────────────────────────────────────────────────
# 구조 결정 반영 — 원본 테이블을 대체하는 DDL
# ─────────────────────────────────────────────────────────────

EXTRA_DDL: dict[str, str] = {
    "core": """
-- ─────────────────────────────────────────────────────────
-- AUTH_IDENTITY — LOCAL_CREDENTIAL + SOCIAL_ACCOUNT 통합
--
-- 요구사항 §9 는 AuthIdentity(provider: LOCAL/TOSS/KAKAO) 하나로 정의한다.
-- 나누면 UNIQUE(provider, provider_user_id) 를 한 곳에서 보장할 수 없고
-- FR-AUTH-008("어떤 방식으로 로그인해도 같은 내부 사용자 ID")을 확인하려면
-- 두 테이블을 봐야 한다.
-- ─────────────────────────────────────────────────────────
CREATE TABLE core.auth_identity (
    auth_identity_id  BIGINT       NOT NULL,
    app_user_id       BIGINT       NOT NULL,
    provider          VARCHAR(20)  NOT NULL,
    provider_user_id  VARCHAR(255) NOT NULL,
    password_hash     VARCHAR(255) NULL,
    link_status       VARCHAR(20)  NOT NULL,
    verified_at       TIMESTAMPTZ  NULL,
    linked_at         TIMESTAMPTZ  NULL,
    created_at        TIMESTAMPTZ  NOT NULL,
    updated_at        TIMESTAMPTZ  NOT NULL,
    CONSTRAINT pk_auth_identity PRIMARY KEY (auth_identity_id),
    CONSTRAINT uq_auth_identity_provider UNIQUE (provider, provider_user_id),
    CONSTRAINT fk_auth_identity_user FOREIGN KEY (app_user_id)
        REFERENCES core.app_user (user_id),
    CONSTRAINT ck_auth_identity_provider
        CHECK (provider IN ('LOCAL', 'TOSS', 'KAKAO')),
    -- FR-AUTH-002 자체 로그인만 비밀번호를 가진다. 원문이 아니라 단방향 Hash 다
    CONSTRAINT ck_auth_identity_local_password CHECK (
        (provider = 'LOCAL' AND password_hash IS NOT NULL)
        OR (provider <> 'LOCAL' AND password_hash IS NULL)
    )
);

COMMENT ON TABLE  core.auth_identity IS '로그인 수단. FR-AUTH-001 3종(LOCAL/TOSS/KAKAO)';
COMMENT ON COLUMN core.auth_identity.provider_user_id IS 'LOCAL 이면 이메일, 소셜이면 제공자 사용자 ID';
COMMENT ON COLUMN core.auth_identity.password_hash IS 'FR-AUTH-002 단방향 Hash. 원문 저장 금지';
""",
    "financial": """
-- ─────────────────────────────────────────────────────────
-- OUTBOX_EVENT — Financial 전용
--
-- 원본 ERD 는 producer_service 컬럼을 둔 공유 테이블이었다.
-- 그러면 Simulation 이 financial 스키마에 INSERT 해야 해서 Data Ownership 위반이고,
-- Transactional Outbox 는 업무 데이터 변경과 같은 트랜잭션에서 써야 하므로
-- 스키마가 다르면 성립하지 않는다. 스키마별로 분리한다.
-- ─────────────────────────────────────────────────────────
CREATE TABLE financial.outbox_event (
    event_id        UUID         NOT NULL,
    aggregate_type  VARCHAR(50)  NOT NULL,
    aggregate_id    VARCHAR(100) NOT NULL,
    event_type      VARCHAR(50)  NOT NULL,
    schema_version  INT          NOT NULL DEFAULT 1,
    business_id     BIGINT       NOT NULL,
    payload         JSONB        NOT NULL,
    status          VARCHAR(20)  NOT NULL,
    occurred_at     TIMESTAMPTZ  NOT NULL,
    published_at    TIMESTAMPTZ  NULL,
    retry_count     INT          NOT NULL DEFAULT 0,
    error_message   VARCHAR(500) NULL,
    created_at      TIMESTAMPTZ  NOT NULL,
    CONSTRAINT pk_financial_outbox_event PRIMARY KEY (event_id),
    CONSTRAINT ck_financial_outbox_status
        CHECK (status IN ('PENDING', 'PUBLISHED', 'FAILED'))
);

CREATE INDEX ix_financial_outbox_pending
    ON financial.outbox_event (status, occurred_at)
    WHERE status = 'PENDING';

COMMENT ON TABLE core_placeholder IS '';
""",
    "simulation": """
-- ─────────────────────────────────────────────────────────
-- OUTBOX_EVENT — Scenario 전용 (SCENARIO_RISK_CHANGED 발행)
-- ─────────────────────────────────────────────────────────
CREATE TABLE simulation.outbox_event (
    event_id        UUID         NOT NULL,
    aggregate_type  VARCHAR(50)  NOT NULL,
    aggregate_id    VARCHAR(100) NOT NULL,
    event_type      VARCHAR(50)  NOT NULL,
    schema_version  INT          NOT NULL DEFAULT 1,
    business_id     BIGINT       NOT NULL,
    payload         JSONB        NOT NULL,
    status          VARCHAR(20)  NOT NULL,
    occurred_at     TIMESTAMPTZ  NOT NULL,
    published_at    TIMESTAMPTZ  NULL,
    retry_count     INT          NOT NULL DEFAULT 0,
    error_message   VARCHAR(500) NULL,
    created_at      TIMESTAMPTZ  NOT NULL,
    CONSTRAINT pk_simulation_outbox_event PRIMARY KEY (event_id),
    CONSTRAINT ck_simulation_outbox_status
        CHECK (status IN ('PENDING', 'PUBLISHED', 'FAILED'))
);

CREATE INDEX ix_simulation_outbox_pending
    ON simulation.outbox_event (status, occurred_at)
    WHERE status = 'PENDING';

-- ─────────────────────────────────────────────────────────
-- PROCESSED_EVENT — Simulation Consumer 멱등성
--
-- 기획서 §49: 단순 event_id UNIQUE 는 V1 에서 처리한 Event 를
-- V2 로 Replay 할 수 없다. processor_version 을 키에 넣는다.
-- ─────────────────────────────────────────────────────────
CREATE TABLE simulation.processed_event (
    event_id          UUID        NOT NULL,
    processor         VARCHAR(50) NOT NULL,
    processor_version VARCHAR(20) NOT NULL,
    event_type        VARCHAR(50) NOT NULL,
    processing_mode   VARCHAR(20) NOT NULL DEFAULT 'LIVE',
    processed_at      TIMESTAMPTZ NOT NULL,
    created_at        TIMESTAMPTZ NOT NULL,
    CONSTRAINT pk_simulation_processed_event
        PRIMARY KEY (event_id, processor, processor_version),
    CONSTRAINT ck_simulation_processing_mode
        CHECK (processing_mode IN ('LIVE', 'REPLAY'))
);
""",
    "notification": """
-- ─────────────────────────────────────────────────────────
-- PROCESSED_EVENT — Notification Consumer 멱등성
-- ─────────────────────────────────────────────────────────
CREATE TABLE notification.processed_event (
    event_id          UUID        NOT NULL,
    processor         VARCHAR(50) NOT NULL,
    processor_version VARCHAR(20) NOT NULL,
    event_type        VARCHAR(50) NOT NULL,
    processing_mode   VARCHAR(20) NOT NULL DEFAULT 'LIVE',
    processed_at      TIMESTAMPTZ NOT NULL,
    created_at        TIMESTAMPTZ NOT NULL,
    CONSTRAINT pk_notification_processed_event
        PRIMARY KEY (event_id, processor, processor_version),
    CONSTRAINT ck_notification_processing_mode
        CHECK (processing_mode IN ('LIVE', 'REPLAY'))
);
""",
}

# financial 쪽 placeholder 주석 제거용
EXTRA_DDL["financial"] = EXTRA_DDL["financial"].replace(
    "\nCOMMENT ON TABLE core_placeholder IS '';\n", ""
)


# ─────────────────────────────────────────────────────────────
# 파서
# ─────────────────────────────────────────────────────────────

COL_RE = re.compile(
    r"^\s*`(?P<name>\w+)`\s+(?P<type>[A-Za-z]+(?:\([\d,\s]+\))?)"
    r"\s+(?P<null>NOT NULL|NULL)"
    r"(?:\s+COMMENT\s+'(?P<comment>.*?)')?\s*,?\s*$"
)


class Table:
    def __init__(self, name: str):
        self.name = name
        self.cols: list[dict] = []
        self.pk: list[str] = []


def parse(sql: str) -> "OrderedDict[str, Table]":
    tables: "OrderedDict[str, Table]" = OrderedDict()

    for m in re.finditer(r"CREATE TABLE `(\w+)`\s*\((.*?)\n\);", sql, re.S):
        t = Table(m.group(1))
        for line in m.group(2).splitlines():
            cm = COL_RE.match(line)
            if cm:
                t.cols.append(
                    {
                        "name": cm.group("name"),
                        "type": cm.group("type").upper().replace(" ", ""),
                        "null": cm.group("null"),
                        "comment": cm.group("comment"),
                    }
                )
        tables[t.name] = t

    for m in re.finditer(
        r"ALTER TABLE `(\w+)` ADD CONSTRAINT `\w+` PRIMARY KEY \(\s*(.*?)\s*\);", sql, re.S
    ):
        name, body = m.group(1), m.group(2)
        if name in tables:
            tables[name].pk = re.findall(r"`(\w+)`", body)

    return tables


def pg_type(t: str) -> str:
    return TYPE_MAP.get(t, t)


def esc(s: str) -> str:
    return s.replace("'", "''")


# ─────────────────────────────────────────────────────────────
# FK 추론 — 같은 스키마 안에서만, 이름이 정확히 일치할 때만
# ─────────────────────────────────────────────────────────────

def infer_fks(tables, schema_of) -> tuple[dict, list[str]]:
    by_lower = {t.lower(): t for t in tables}
    fks: dict[str, list[tuple[str, str, str]]] = {}
    unresolved: list[str] = []

    for tname, t in tables.items():
        sch = schema_of.get(tname)
        if not sch:
            continue
        pk_cols = set(t.pk)
        for c in t.cols:
            col = c["name"]
            if not col.endswith("_id") or col in pk_cols:
                continue
            if col in NOT_FK:
                continue
            target = COLUMN_ALIAS.get(col) or by_lower.get(col[:-3])
            if target is None:
                unresolved.append(f"{tname}.{col} — 대상 테이블을 이름으로 찾지 못함")
                continue
            if schema_of.get(target) != sch:
                unresolved.append(
                    f"{tname}.{col} → {target} (스키마 {sch} ≠ {schema_of.get(target)}) — FK 생략"
                )
                continue
            tgt_pk = tables[target].pk
            if len(tgt_pk) != 1:
                unresolved.append(f"{tname}.{col} → {target} PK 가 복합키 — FK 생략")
                continue
            fks.setdefault(tname, []).append((col, target.lower(), tgt_pk[0]))

    return fks, unresolved


# ─────────────────────────────────────────────────────────────
# 생성
# ─────────────────────────────────────────────────────────────

def render(schema: str, tables, schema_of, fks) -> str:
    out = [
        f"-- {schema} 스키마 초기 DDL",
        "-- infra/erd/convert_erd.py 가 생성한다. 직접 수정하지 말고 스크립트를 고칠 것.",
        "--",
        "-- 규칙",
        "--   TIMESTAMPTZ  전 구간 Asia/Seoul (docs 3-1). TIMESTAMP 는 타임존을 버린다",
        "--   금액          BIGINT (원 단위 정수, FR-NORM-003). FLOAT/DOUBLE 금지",
        "--   FK            같은 스키마 안에서만. business_id 등은 값 복사",
        "",
    ]

    mine = [n for n, s in schema_of.items() if s == schema and n in tables]

    for tname in mine:
        t = tables[tname]
        low = tname.lower()
        out.append(f"CREATE TABLE {schema}.{low} (")
        lines = []
        width = max((len(c["name"]) for c in t.cols), default=10)
        for c in t.cols:
            lines.append(
                f"    {c['name']:<{width}}  {pg_type(c['type']):<14} {c['null']}"
            )
        if t.pk:
            lines.append(f"    CONSTRAINT pk_{low} PRIMARY KEY ({', '.join(t.pk)})")
        out.append(",\n".join(lines))
        out.append(");")
        out.append("")

        for c in t.cols:
            if c["comment"]:
                out.append(
                    f"COMMENT ON COLUMN {schema}.{low}.{c['name']} IS '{esc(c['comment'])}';"
                )
        out.append("")

    if schema in EXTRA_DDL:
        out.append(EXTRA_DDL[schema].strip())
        out.append("")

    # FK 는 테이블을 전부 만든 뒤에 건다.
    # CREATE TABLE 안에 넣으면 ERD 순서에 따라 "relation does not exist" 가 난다.
    fk_lines = []
    for tname in mine:
        for col, tgt, tgt_pk in fks.get(tname, []):
            low = tname.lower()
            fk_lines.append(
                f"ALTER TABLE {schema}.{low}\n"
                f"    ADD CONSTRAINT fk_{low}_{col[:-3]} FOREIGN KEY ({col})\n"
                f"    REFERENCES {schema}.{tgt} ({tgt_pk});"
            )
    if fk_lines:
        out.append("-- ─────────────────────────────────────────────────────────")
        out.append("-- FK — 같은 스키마 안에서만 건다.")
        out.append("-- 스키마를 넘는 참조(business_id, twin_version_id 등)는 값 복사로 둔다.")
        out.append("-- ─────────────────────────────────────────────────────────")
        out.extend(fk_lines)
        out.append("")

    if schema in UNIQUE_CONSTRAINTS:
        out.append("-- ─────────────────────────────────────────────────────────")
        out.append("-- 멱등성 UNIQUE (NFR-003)")
        out.append("-- 애플리케이션 코드만으로는 동시 요청에서 샌다. DB 가 최종 방어선이다.")
        out.append("-- ─────────────────────────────────────────────────────────")
        for cname, cols, why in UNIQUE_CONSTRAINTS[schema]:
            tbl = UNIQUE_TABLE[cname]
            out.append(f"-- {why}")
            out.append(
                f"ALTER TABLE {schema}.{tbl}\n"
                f"    ADD CONSTRAINT {cname} UNIQUE ({', '.join(cols)});"
            )
        out.append("")

    partials = [x for x in PARTIAL_UNIQUE if x[1] == schema]
    if partials:
        out.append("-- ─────────────────────────────────────────────────────────")
        out.append("-- 부분 UNIQUE 인덱스")
        out.append("-- CONSTRAINT 로는 대표는 하나 를 표현할 수 없다.")
        out.append("-- UNIQUE(a, is_primary) 는 is_primary=false 인 행까지 하나로 묶는다.")
        out.append("-- ─────────────────────────────────────────────────────────")
        for iname, _, tbl, cols, where, why in partials:
            out.append(f"-- {why}")
            out.append(
                f"CREATE UNIQUE INDEX {iname}\n"
                f"    ON {schema}.{tbl} ({', '.join(cols)})\n"
                f"    WHERE {where};"
            )
        out.append("")

    return "\n".join(out)


def main() -> int:
    if len(sys.argv) < 2:
        print(__doc__)
        return 1

    src = Path(sys.argv[1])
    sql = src.read_text(encoding="utf-8-sig")  # BOM 제거
    tables = parse(sql)

    outdir = Path(__file__).parent / "out"
    outdir.mkdir(exist_ok=True)

    schema_of = {k: v for k, v in SCHEMA_MAP.items()}
    unknown = [t for t in tables if t not in schema_of and t not in REPLACED]
    fks, unresolved = infer_fks(tables, schema_of)

    for schema in SCHEMAS:
        path = outdir / f"V1__init_{schema}.sql"
        path.write_text(render(schema, tables, schema_of, fks), encoding="utf-8")

    report = [
        f"원본            {src}",
        f"파싱된 테이블   {len(tables)}개",
        f"배분된 테이블   {len([t for t in tables if t in schema_of])}개",
        f"대체된 테이블   {len([t for t in tables if t in REPLACED])}개 ({', '.join(sorted(REPLACED))})",
        f"추론된 FK       {sum(len(v) for v in fks.values())}개",
        "",
        "── 스키마 미지정 (SCHEMA_MAP 에 추가 필요) ──",
    ]
    report += [f"  {t}" for t in unknown] or ["  없음"]
    report += ["", "── FK 를 걸지 않은 참조 (확인 필요) ──"]
    report += [f"  {u}" for u in unresolved] or ["  없음"]
    (outdir / "report.txt").write_text("\n".join(report), encoding="utf-8")
    print("\n".join(report))
    return 0


if __name__ == "__main__":
    sys.exit(main())
