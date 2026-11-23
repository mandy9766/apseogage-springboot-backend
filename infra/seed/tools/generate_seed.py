#!/usr/bin/env python3
"""12개월 비식별 Seed·골든 정답 Fixture 생성기 (INF-003).

Spec: docs/specs/2026-09-09-golden-seed-fixture.md
근거 Requirement: FR-DATA-021, FR-DATA-022, FR-BT-001, FR-BT-002, FR-BT-003,
                 NFR-001, NFR-002, NFR-004, NFR-006, BR-030

이 파일이 Fixture 의 "생성 규칙"이다. manifest.generatorRuleVersion 이 이 파일의 버전이다.

규칙
----
1. 난수를 쓰지 않는다. 모든 값이 날짜와 상수로부터 결정된다 (NFR-001).
2. 금액은 int 만 쓴다. float 를 거치면 원 단위 정수가 깨진다 (FR-NORM-003).
3. 골든 정답은 Java Engine 을 호출하지 않고 여기서 독립적으로 계산한다 (FR-BT-003).
   Engine 과 같은 규칙을 두 번 구현해 서로 대조하는 것이 골든 데이터셋의 목적이다.
4. 사업장 식별자를 넣지 않는다. 적재 시 바인딩한다 (Spec §Fixture 바인딩).

사용법
------
    python infra/seed/tools/generate_seed.py            # 생성
    python infra/seed/tools/generate_seed.py --verify   # 재생성 후 해시 동일 확인
"""

from __future__ import annotations

import argparse
import hashlib
import json
import shutil
import sys
import tempfile
from datetime import date, timedelta
from pathlib import Path

# ────────────────────────────────────────────────────────────
# 버전과 기간

SEED_VERSION = "1.0.0"
INPUT_SCHEMA_VERSION = 1
GENERATOR_RULE_VERSION = "1.0.0"

TIME_ZONE = "Asia/Seoul"
HISTORY_START = date(2025, 9, 1)
HISTORY_END = date(2026, 8, 31)
BASE_MONTH = "2026-09"
PLANNING_BASE_DATE = date(2026, 9, 1)

# Engine 계약 (FR-SIM-003, FR-TWIN-007).
#
# 두 축을 **이어 붙이지 않는다.** 같은 입력으로 따로 계산한다.
#   일단위 축: 기준일부터 30일          (2026-09-01 ~ 2026-09-30)
#   월단위 축: 기준월 포함 12개월        (2026-09 ~ 2027-08)
#
# FR-TWIN-007 인수조건: "2026-09 기준이면 2026-09~2027-08 의 12칸이다.
# 30일 뒤에 12개월을 붙이지 않는다." 30일 뒤에 12개월을 붙이면 13개월이 된다
# (docs/FINANCIAL_SIMULATION_POLICY.md §259 "13개월 생성 금지").
PLANNING_DAILY_DAYS = 30
PLANNING_MONTHLY_MONTHS = 12

STORE_CODE = "SEED-STORE-01"
STORE_ID = 1
TWIN_VERSION = 1

# 최소 유지 잔액 (FR-SIM-006). 사업자가 정하는 값이므로 Fixture 가 고정한다.
MINIMUM_RESERVE = 5_000_000

ROOT = Path(__file__).resolve().parents[3]
OUT_DIR = ROOT / "infra" / "seed" / SEED_VERSION

# 사람이 손으로 쓴 검산 문서. **생성기가 만들지 않는다** — 그래서 생성 디렉터리 밖에 둔다.
# 여기 값을 테스트가 리터럴로 단언한다. 근거와 정답이 같은 소스에서 나오면
# 골든 데이터셋이 아니라 자기 자신과의 비교가 된다 (FR-BT-003).
HAND_CHECK_SOURCE = ROOT / "infra" / "seed" / "hand-check" / (SEED_VERSION + ".md")

# ────────────────────────────────────────────────────────────
# 계좌 · 부채

ACC_MAIN = "seed-acct-main"
ACC_RESERVE = "seed-acct-reserve"
LOAN_ID = "seed-loan-01"

# 계좌번호는 시연용 더미다. 실제 계좌번호 형태를 흉내 내되 유효한 번호가 아니며
# 정규화 결과·로그에는 마스킹된 값만 남는다 (NFR-006).
ACC_NUMBERS = {ACC_MAIN: "9990112233445", ACC_RESERVE: "9990556677889"}

# 역사 구간 어느 시점에도 잔액이 음수가 되지 않을 만큼은 있어야 한다.
# 마이너스 통장 계약이 이 Fixture 에 없으므로 OBSERVED 원장의 음수 잔액은
# 있을 수 없는 값이고, Dashboard '현재 잔액'·이상 탐지 시연도 왜곡한다.
OPENING_BALANCE = {ACC_MAIN: 7_500_000, ACC_RESERVE: 2_400_000}

LOAN_OPENING_OUTSTANDING = 28_400_000
LOAN_ANNUAL_RATE_BP = 485          # 4.85% — 베이시스포인트 정수로 둔다
LOAN_REPAYMENT_DAY = 20
LOAN_REPAYMENT_AMOUNT = 1_150_000  # 원리금균등. 이자를 뺀 나머지가 원금이다

RESERVE_ANNUAL_RATE_BP = 240       # 여유자금 계좌 예금 이자 2.40%

# ────────────────────────────────────────────────────────────
# 달력 (Spec §구현 범위 — 영업일 계산은 calendar.json 만 참조한다)

WEEKLY_CLOSED_WEEKDAY = 0  # 월요일 정기 휴무

# 시연용 고정 휴무일이다. 공휴일 정본이 아니다 — 이 Fixture 안에서만 쓴다.
CLOSED_DATES: dict[str, str] = {
    "2025-10-06": "추석 연휴 휴무",
    "2025-10-07": "추석 연휴 휴무",
    "2025-12-25": "성탄절 휴무",
    "2026-01-01": "신정 휴무",
    "2026-02-17": "설 연휴 휴무",
    "2026-02-18": "설 연휴 휴무",
    "2026-05-05": "어린이날 휴무",
    "2026-08-15": "광복절 휴무",
    "2026-09-25": "추석 연휴 휴무",
    "2026-10-03": "개천절 휴무",
    "2026-12-25": "성탄절 휴무",
    "2027-01-01": "신정 휴무",
    "2027-02-08": "설 연휴 휴무",
    "2027-02-09": "설 연휴 휴무",
    "2027-05-05": "어린이날 휴무",
    "2027-08-15": "광복절 휴무",
}


def is_business_day(day: date) -> bool:
    """영업일 판정. 이 함수 밖에서 요일·휴일을 다시 계산하지 않는다."""
    if day.weekday() == WEEKLY_CLOSED_WEEKDAY:
        return False
    return day.isoformat() not in CLOSED_DATES


# ────────────────────────────────────────────────────────────
# 매출 모델 — 난수 없음

# 결제수단별 기준 일매출 (영업일, 요일·계절 보정 전)
BASE_DAILY_SALES = {
    "CARD": 350_000,
    "CASH": 74_000,
    "EASY_PAY": 120_000,
    "DELIVERY_APP": 190_000,
}

# 요일 보정 (%). 월요일은 휴무라 값이 없다.
WEEKDAY_FACTOR = {1: 92, 2: 95, 3: 100, 4: 118, 5: 135, 6: 128}

# 계절 보정 (%) — 여름 성수기 · 겨울 비수기 (BR-030 "검증 가능한 계절성")
MONTH_FACTOR = {1: 88, 2: 85, 3: 95, 4: 100, 5: 108, 6: 115,
                7: 122, 8: 120, 9: 105, 10: 100, 11: 94, 12: 98}

# 기준 주문 단가 — 주문 수는 매출 / 단가로 되돌려 만든다 (FR-DATA-006)
UNIT_PRICE = {"CARD": 9_800, "CASH": 7_400, "EASY_PAY": 8_600, "DELIVERY_APP": 17_300}


def round100(value: int) -> int:
    """원 단위 정수 유지. 100원 단위로 떨어뜨려 시연 화면의 자릿수를 읽기 쉽게 한다."""
    return ((value + 50) // 100) * 100


def ripple(day: date) -> int:
    """일자별 미세 변동 (95~105%).

    완전히 같은 주가 반복되면 반복 패턴 탐지가 자명해져 검증이 의미를 잃는다.
    난수 대신 날짜에서 결정론적으로 만든다.
    """
    return 100 + ((day.day * 7 + day.month * 3) % 11) - 5


def gross_sales(day: date, method: str) -> int:
    if not is_business_day(day):
        return 0
    base = BASE_DAILY_SALES[method]
    value = base * WEEKDAY_FACTOR[day.weekday()] * MONTH_FACTOR[day.month] * ripple(day)
    return round100(value // 1_000_000)


def cancel_amount(day: date, method: str, gross: int) -> int:
    """카드 취소 (FR-BT-002 'POS 취소·환불')."""
    if method == "CARD" and day.day in (8, 19) and gross > 0:
        return round100(gross * 4 // 100)
    return 0


def refund_amount(day: date, method: str, gross: int) -> int:
    """배달 환불 (FR-BT-002 'POS 취소·환불')."""
    if method == "DELIVERY_APP" and day.day in (12, 26) and gross > 0:
        return round100(gross * 6 // 100)
    return 0


def days_between(start: date, end: date):
    day = start
    while day <= end:
        yield day
        day += timedelta(days=1)


def build_pos_rows(start: date, end: date) -> list[dict]:
    rows = []
    for day in days_between(start, end):
        business_day = is_business_day(day)
        for method in ("CARD", "CASH", "EASY_PAY", "DELIVERY_APP"):
            gross = gross_sales(day, method)
            cancel = cancel_amount(day, method, gross)
            refund = refund_amount(day, method, gross)
            net = gross - cancel - refund
            order_count = 0 if gross == 0 else max(1, gross // UNIT_PRICE[method])
            rows.append({
                "sourceRecordId": f"pos-{day.isoformat()}-{method}",
                "salesDate": day.isoformat(),
                "paymentMethod": method,
                "grossSalesAmount": gross,
                "cancelAmount": cancel,
                "refundAmount": refund,
                "netSalesAmount": net,
                "orderCount": order_count,
                "businessDay": business_day,
            })
    return rows


# ────────────────────────────────────────────────────────────
# 정산 — 카드 정산사 1곳 · 배달 정산사 1곳

CARD_FEE_BP = 210          # 가맹점 수수료 2.10%
DELIVERY_BROKERAGE_BP = 680   # 중개이용료 6.80%
DELIVERY_PAYMENT_BP = 300     # 결제정산이용료 3.00%
DELIVERY_RIDER_BP = 900       # 배달비 9.00%

# 정산 지연 사례 (FR-BT-002 '정산 지연'). 정산사 사정으로 4일 밀린 1건.
DELAYED_CARD_PERIOD_START = date(2026, 3, 2)
DELAY_DAYS = 4


def week_start(day: date) -> date:
    return day - timedelta(days=day.weekday())


def half_month_period(day: date) -> tuple[date, date]:
    if day.day <= 15:
        return day.replace(day=1), day.replace(day=15)
    return day.replace(day=16), month_end(day)


def month_end(day: date) -> date:
    if day.month == 12:
        return date(day.year, 12, 31)
    return date(day.year, day.month + 1, 1) - timedelta(days=1)


def add_months(day: date, months: int) -> date:
    total = (day.year * 12 + day.month - 1) + months
    year, month = divmod(total, 12)
    month += 1
    last = (date(year + 1, 1, 1) if month == 12 else date(year, month + 1, 1)) - timedelta(days=1)
    return date(year, month, min(day.day, last.day))


def build_settlements(pos_rows: list[dict]) -> list[dict]:
    """POS 순매출을 정산 예정으로 바꾼다.

    공제는 정산 레코드 안에만 존재한다. 별도의 '수수료' 출금 거래를 만들지 않는다 —
    그렇게 하면 수수료가 두 번 빠진다 (FR-BT-002 '수수료 중복 방지').
    """
    card_weeks: dict[date, int] = {}
    delivery_halves: dict[tuple[date, date], int] = {}

    for row in pos_rows:
        day = date.fromisoformat(row["salesDate"])
        net = row["netSalesAmount"]
        if net <= 0:
            continue
        if row["paymentMethod"] in ("CARD", "EASY_PAY"):
            card_weeks[week_start(day)] = card_weeks.get(week_start(day), 0) + net
        elif row["paymentMethod"] == "DELIVERY_APP":
            key = half_month_period(day)
            delivery_halves[key] = delivery_halves.get(key, 0) + net

    rows: list[dict] = []

    for start in sorted(card_weeks):
        gross = card_weeks[start]
        end = start + timedelta(days=6)
        deduction = round100(gross * CARD_FEE_BP // 10_000)
        delayed = start == DELAYED_CARD_PERIOD_START
        paid_on = start + timedelta(days=9 + (DELAY_DAYS if delayed else 0))
        rows.append({
            "sourceRecordId": f"stl-card-{start.isoformat()}",
            "paymentChannel": "CARD",
            "salesPeriodStart": start.isoformat(),
            "salesPeriodEnd": end.isoformat(),
            "grossAmount": gross,
            "deductionAmount": deduction,
            "expectedNetAmount": gross - deduction,
            "expectedSettlementDate": paid_on.isoformat(),
            "deductionBreakdown": {"가맹점수수료": deduction},
            "delayed": delayed,
            "delayDays": DELAY_DAYS if delayed else 0,
        })

    for (start, end) in sorted(delivery_halves):
        gross = delivery_halves[(start, end)]
        brokerage = round100(gross * DELIVERY_BROKERAGE_BP // 10_000)
        payment = round100(gross * DELIVERY_PAYMENT_BP // 10_000)
        rider = round100(gross * DELIVERY_RIDER_BP // 10_000)
        deduction = brokerage + payment + rider
        paid_on = end + timedelta(days=5)
        rows.append({
            "sourceRecordId": f"stl-delivery-{start.isoformat()}",
            "paymentChannel": "DELIVERY",
            "salesPeriodStart": start.isoformat(),
            "salesPeriodEnd": end.isoformat(),
            "grossAmount": gross,
            "deductionAmount": deduction,
            "expectedNetAmount": gross - deduction,
            "expectedSettlementDate": paid_on.isoformat(),
            "deductionBreakdown": {
                "중개이용료": brokerage, "결제정산이용료": payment, "배달비": rider,
            },
            "delayed": False,
            "delayDays": 0,
        })

    rows.sort(key=lambda r: (r["expectedSettlementDate"], r["sourceRecordId"]))
    return rows


# ────────────────────────────────────────────────────────────
# 비용

PAYROLL = 6_900_000        # 매월 10일
RENT = 2_900_000           # 매월 25일
OTHER_FIXED = 420_000      # 매월 18일 (보험·통신·소모품)
UTILITY_BASE = 480_000     # 매월 15일

# 원재료 원가율 (%). 2026-04 부터 단가 인상으로 올라간다 (FR-BT-002 '원재료 사용량·단가 변화').
MATERIAL_RATE_BEFORE = 30
MATERIAL_RATE_AFTER = 32
MATERIAL_RATE_CHANGE_FROM = date(2026, 4, 1)

# 일회성 지출 (역사 구간) — FR-DATA-022 '일회성'
ONE_OFF_EXPENSES = [
    ("2025-11-14", 3_200_000, "주방설비 구매", "설비"),
    ("2026-05-22", 2_450_000, "인테리어 보수", "설비"),
]

# 예정 지출 (미래) — FR-DATA-022 '예정 지출'. Baseline 의 Cash Gap 을 만든다.
def planned_expense_id(iso: str) -> str:
    """예정 지출 원본 ID. raw·normalized·twin 이 같은 값을 쓴다."""
    return "planned-" + iso


PLANNED_EXPENSES = [
    ("2026-11-20", 18_000_000, "주방설비 일괄 교체 대금", "설비"),
    ("2026-12-31", 2_800_000, "부가가치세 예정 납부", "세금"),
    ("2027-03-15", 3_000_000, "임대차 갱신 보증금 증액", "임차"),
]


def utility_amount(day: date) -> int:
    if day.month in (6, 7, 8):
        return UTILITY_BASE + 380_000
    if day.month in (12, 1, 2):
        return UTILITY_BASE + 290_000
    return UTILITY_BASE


def material_rate(day: date) -> int:
    return MATERIAL_RATE_AFTER if day >= MATERIAL_RATE_CHANGE_FROM else MATERIAL_RATE_BEFORE


def net_sales_between(pos_by_date: dict[str, int], start: date, end: date) -> int:
    return sum(pos_by_date.get(d.isoformat(), 0) for d in days_between(start, end))


# ────────────────────────────────────────────────────────────
# 계좌 거래 생성

def build_transactions(pos_rows: list[dict], settlements: list[dict],
                       start: date, end: date) -> list[dict]:
    """계좌 입출금을 만든다.

    POS 매출은 여기서 그대로 현금 유입이 되지 않는다 (BR-001).
    카드·간편결제·배달은 정산 입금으로, 현금만 주간 입금으로 들어온다.
    """
    cash_net: dict[str, int] = {}
    total_net: dict[str, int] = {}
    for row in pos_rows:
        day = row["salesDate"]
        total_net[day] = total_net.get(day, 0) + row["netSalesAmount"]
        if row["paymentMethod"] == "CASH":
            cash_net[day] = cash_net.get(day, 0) + row["netSalesAmount"]

    tx: list[dict] = []

    def add(day: date, account: str, direction: str, amount: int,
            description: str, category: str, record_id: str, counterparty: str | None = None):
        if amount <= 0 or day < start or day > end:
            return
        tx.append({
            "sourceRecordId": record_id,
            "externalAccountId": account,
            "occurredDate": day.isoformat(),
            "direction": direction,
            "amount": amount,
            "description": description,
            "category": category,
            "counterpartyName": counterparty,
        })

    # 정산 입금
    for row in settlements:
        paid_on = date.fromisoformat(row["expectedSettlementDate"])
        label = "카드정산 입금" if row["paymentChannel"] == "CARD" else "배달정산 입금"
        add(paid_on, ACC_MAIN, "IN", row["expectedNetAmount"], label, "정산입금",
            f"tx-{row['sourceRecordId']}", counterparty=label.split()[0] + "정산사")

    # 현금 매출 주간 입금 — 직전 주(월~일) 현금을 다음 주 화요일에 넣는다
    weeks = sorted({week_start(date.fromisoformat(d)) for d in cash_net})
    for w in weeks:
        amount = sum(cash_net.get((w + timedelta(days=i)).isoformat(), 0) for i in range(7))
        add(w + timedelta(days=8), ACC_MAIN, "IN", amount, "현금매출 입금", "현금입금",
            f"tx-cash-{w.isoformat()}")

    # 반복비 · 원재료 · 부채 — 월 단위
    month = date(start.year, start.month, 1)
    outstanding = LOAN_OPENING_OUTSTANDING
    while month <= end:
        add(month.replace(day=10), ACC_MAIN, "OUT", PAYROLL, "인건비 이체", "인건비",
            f"tx-payroll-{month.strftime('%Y-%m')}")
        add(month.replace(day=25), ACC_MAIN, "OUT", RENT, "임대료 이체", "임대료",
            f"tx-rent-{month.strftime('%Y-%m')}")
        add(month.replace(day=15), ACC_MAIN, "OUT", utility_amount(month), "공과금 자동이체",
            "공과금", f"tx-utility-{month.strftime('%Y-%m')}")
        add(month.replace(day=18), ACC_MAIN, "OUT", OTHER_FIXED, "고정비 자동이체", "기타고정비",
            f"tx-fixed-{month.strftime('%Y-%m')}")

        # 원재료 — 직전 반달 순매출에 원가율을 곱한다.
        # 20일: 당월 1~15일 / 다음 달 5일: 당월 16~말일
        first_half = net_sales_between(total_net, month, month.replace(day=15))
        second_half = net_sales_between(total_net, month.replace(day=16), month_end(month))
        add(month.replace(day=20), ACC_MAIN, "OUT",
            round100(first_half * material_rate(month) // 100), "식자재 결제", "식자재",
            f"tx-material-{month.strftime('%Y-%m')}-1")
        next_month = add_months(month, 1)
        add(next_month.replace(day=5), ACC_MAIN, "OUT",
            round100(second_half * material_rate(month) // 100), "식자재 결제", "식자재",
            f"tx-material-{month.strftime('%Y-%m')}-2")

        # 부채 상환 — 원금과 이자를 분리해 남긴다 (FR-DATA-004, FR-BT-002 '부채 원금·이자')
        interest = round100(outstanding * LOAN_ANNUAL_RATE_BP // (10_000 * 12))
        principal = LOAN_REPAYMENT_AMOUNT - interest
        repay_on = month.replace(day=LOAN_REPAYMENT_DAY)
        add(repay_on, ACC_MAIN, "OUT", interest, "대출이자 상환", "대출이자",
            f"tx-loan-interest-{month.strftime('%Y-%m')}")
        add(repay_on, ACC_MAIN, "OUT", principal, "대출원금 상환", "대출원금",
            f"tx-loan-principal-{month.strftime('%Y-%m')}")
        outstanding -= principal

        month = next_month

    # 일회성 지출
    for iso, amount, title, category in ONE_OFF_EXPENSES:
        add(date.fromisoformat(iso), ACC_MAIN, "OUT", amount, title, category,
            f"tx-oneoff-{iso}")

    # 예정 지출 — 확정 집행일에 출금된다.
    # 원본 ID 를 raw·normalized·twin 에서 하나로 쓴다. 두 벌이면 SCH 적재와 Twin 병합에서
    # 멱등 키가 갈라진다.
    for iso, amount, title, category in PLANNED_EXPENSES:
        add(date.fromisoformat(iso), ACC_MAIN, "OUT", amount, title, category,
            planned_expense_id(iso))

    # 여유자금 계좌 예금 이자 — 분기 말일
    reserve_balance = OPENING_BALANCE[ACC_RESERVE]
    quarter = date(start.year, start.month, 1)
    while quarter <= end:
        if quarter.month in (3, 6, 9, 12):
            day = month_end(quarter)
            interest = round100(reserve_balance * RESERVE_ANNUAL_RATE_BP // (10_000 * 4))
            add(day, ACC_RESERVE, "IN", interest, "예금이자", "예금이자",
                f"tx-reserve-interest-{quarter.strftime('%Y-%m')}")
            if start <= day <= end:
                reserve_balance += interest
        quarter = add_months(quarter, 1)

    tx.sort(key=lambda t: (t["occurredDate"], t["sourceRecordId"]))
    return tx


def apply_running_balance(transactions: list[dict]) -> list[dict]:
    """계좌별 누적 잔액을 채운다. 제공자의 '거래 후 잔액' 과 같은 의미다."""
    balance = dict(OPENING_BALANCE)
    out = []
    for t in transactions:
        account = t["externalAccountId"]
        delta = t["amount"] if t["direction"] == "IN" else -t["amount"]
        balance[account] += delta
        out.append({**t, "balanceAfter": balance[account]})
    return out


# ────────────────────────────────────────────────────────────
# Engine 복제 — 골든 정답을 Java Engine 없이 독립적으로 계산한다 (FR-BT-003)
#
# 같은 규칙(FR-SIM-003~010)을 두 번 구현해 서로 대조하는 것이 목적이다.
# Java 쪽 계산을 여기로 복사해 오면 골든 데이터셋의 의미가 사라진다.

def daily_buckets(base_date: date, days: int = PLANNING_DAILY_DAYS) -> list[dict]:
    """일단위 축 — 기준일부터 days 일. 진단·상세용 (FR-SIM-003)."""
    return [{"granularity": "DAILY",
             "start": base_date + timedelta(days=i),
             "end": base_date + timedelta(days=i)}
            for i in range(days)]


def monthly_buckets(base_date: date, months: int = PLANNING_MONTHLY_MONTHS) -> list[dict]:
    """월단위 축 — <b>기준월을 포함한</b> months 개월 (FR-TWIN-007).

    기준일이 2026-09-01 이면 2026-09 ~ 2027-08 의 12칸이다.
    일단위 축 뒤에 붙이지 않는다 — 그러면 13개월이 된다.
    """
    buckets = []
    cursor = base_date
    for _ in range(months):
        end = add_months(cursor, 1) - timedelta(days=1)
        buckets.append({"granularity": "MONTHLY", "start": cursor, "end": end})
        cursor = end + timedelta(days=1)
    return buckets


def run_engine(opening_balance: int, minimum_reserve: int,
               entries: list[dict], buckets: list[dict]) -> dict:
    """FR-SIM-003~010 을 그대로 계산한다.

    축(buckets)을 인자로 받는다. 일단위 축과 월단위 축은 <b>같은 입력</b>으로
    <b>따로</b> 계산해야 하기 때문이다 (FR-SIM-003).

    정렬 기준은 (날짜, origin 이름, 금액)이다. 날짜만으로 정렬하면 같은 날 항목의
    순서가 입력 순서에 좌우돼 결과가 흔들릴 수 있다 (NFR-001).
    """
    ordered = sorted(entries, key=lambda e: (e["date"], e["origin"], e["amount"]))

    points = []
    balance = opening_balance
    cursor = 0
    for bucket in buckets:
        opening = balance
        inflow = 0
        outflow = 0
        while cursor < len(ordered) and date.fromisoformat(ordered[cursor]["date"]) < bucket["start"]:
            cursor += 1
        while cursor < len(ordered) and bucket["start"] <= date.fromisoformat(ordered[cursor]["date"]) <= bucket["end"]:
            amount = ordered[cursor]["amount"]
            if amount < 0:
                outflow += -amount
            else:
                inflow += amount
            cursor += 1
        balance = opening + inflow - outflow
        points.append({
            "date": bucket["start"].isoformat(),
            "granularity": bucket["granularity"],
            "openingBalance": opening,
            "inflow": inflow,
            "outflow": outflow,
            "closingBalance": balance,
        })

    # 최저 잔액 — 같은 값이 여러 번이면 가장 이른 지점 (FR-SIM-007)
    lowest = points[0]
    for p in points:
        if p["closingBalance"] < lowest["closingBalance"]:
            lowest = p

    # Cash Gap (BR-005) — 종료 잔액이 음수인 첫 구간
    cash_gap = None
    first = next((i for i, p in enumerate(points) if p["closingBalance"] < 0), None)
    if first is not None:
        recovered = next((points[i]["date"] for i in range(first + 1, len(points))
                          if points[i]["closingBalance"] >= 0), None)
        cash_gap = {
            "firstOccurredOn": points[first]["date"],
            "maximumShortfall": abs(lowest["closingBalance"]),
            "recoveredOn": recovered,
        }

    # 최소 유지 잔액 위반 (BR-006) — 0원 이상이지만 기준 미만. Cash Gap 과 독립이다.
    reserve_breach = None
    first = next((i for i, p in enumerate(points)
                  if 0 <= p["closingBalance"] < minimum_reserve), None)
    if first is not None:
        recovered = next((points[i]["date"] for i in range(first + 1, len(points))
                          if points[i]["closingBalance"] >= minimum_reserve), None)
        reserve_breach = {
            "firstOccurredOn": points[first]["date"],
            "minimumReserve": minimum_reserve,
            "recoveredOn": recovered,
        }

    return {
        "periodStart": buckets[0]["start"].isoformat(),
        "periodEnd": buckets[-1]["end"].isoformat(),
        "timeline": points,
        "lowestPoint": {"date": lowest["date"], "closingBalance": lowest["closingBalance"]},
        "safetyMargin": {
            "amount": lowest["closingBalance"] - minimum_reserve,
            "lowestBalance": lowest["closingBalance"],
            "lowestBalanceOn": lowest["date"],
        },
        "cashGap": cash_gap,
        "reserveBreach": reserve_breach,
    }


# ────────────────────────────────────────────────────────────
# 골든 시나리오 (FR-BT-002 필수 사례)

def monthly(start: date, months: int, day: int, amount: int, label: str,
            case_id: str) -> list[dict]:
    entries = []
    for i in range(months):
        when = add_months(start, i).replace(day=day)
        entries.append({"date": when.isoformat(), "amount": amount, "origin": "SCENARIO",
                        "label": label, "sourceRecordId": "%s-%02d" % (case_id, i + 1)})
    return entries


def once(when: str, amount: int, label: str, case_id: str) -> list[dict]:
    return [{"date": when, "amount": amount, "origin": "SCENARIO", "label": label,
             "sourceRecordId": case_id + "-01"}]


def scenario_cases() -> list[dict]:
    """Decision Card 가 만들어내는 추가 현금흐름. 모두 SCENARIO origin 이다."""
    return [
        {
            "caseId": "CASE-01-HIRING", "kind": "SCENARIO",
            "title": "직원 1명 채용",
            "requirement": "FR-BT-002",
            "description": "2026-10 부터 2027-08 까지 매월 10일 인건비 2,600,000원 증가",
            "entries": monthly(date(2026, 10, 1), 11, 10, -2_600_000,
                               "채용 인건비", "CASE-01-HIRING"),
        },
        {
            "caseId": "CASE-02-EQUIPMENT-LUMPSUM", "kind": "SCENARIO",
            "title": "장비 일시불 구매",
            "requirement": "FR-BT-002",
            "description": "2026-10-15 에 6,500,000원 일시 지출",
            "entries": once("2026-10-15", -6_500_000, "장비 일시불",
                            "CASE-02-EQUIPMENT-LUMPSUM"),
        },
        {
            "caseId": "CASE-03-EQUIPMENT-INSTALLMENT", "kind": "SCENARIO",
            "title": "장비 6개월 분할 구매",
            "requirement": "FR-BT-002",
            "description": "같은 장비를 6개월 분할. 할부 수수료 220,000원이 붙어 총액이 6,720,000원이다",
            "entries": monthly(date(2026, 10, 15), 6, 15, -1_120_000,
                               "장비 할부금", "CASE-03-EQUIPMENT-INSTALLMENT"),
        },
        {
            "caseId": "CASE-04-MATERIAL-PRICE", "kind": "SCENARIO",
            "title": "원재료 단가 인상",
            "requirement": "FR-BT-002",
            "description": "2026-10 부터 2027-08 까지 매월 20일 원재료비 430,000원 증가",
            "entries": monthly(date(2026, 10, 1), 11, 20, -430_000,
                               "원재료 단가 인상분", "CASE-04-MATERIAL-PRICE"),
        },
        {
            "caseId": "CASE-05-COST-SUBSTITUTION", "kind": "SCENARIO",
            "title": "외주 배달 중단 후 자체 배달 전환",
            "requirement": "FR-BT-002",
            "description": "중단한 비용(+780,000)과 새로 생기는 비용(-1,150,000)이 같은 달에 함께 반영된다",
            "entries": (monthly(date(2026, 10, 1), 11, 20, 780_000,
                                "외주 배달비 중단", "CASE-05-SUBSTITUTION-STOP")
                        + monthly(date(2026, 10, 1), 11, 10, -1_150_000,
                                  "자체 배달 인건비", "CASE-05-SUBSTITUTION-START")),
        },
        {
            "caseId": "CASE-09-MIDMONTH-CASHGAP", "kind": "SCENARIO",
            "title": "월중 Cash Gap",
            "requirement": "FR-BT-002",
            "description": "2026-09-12 일단위 구간에서 잔액이 음수가 되고 09-16 에 회복한다. 월 합계로는 보이지 않는다",
            "entries": (once("2026-09-12", -19_000_000, "월중 일시 지출",
                             "CASE-09-MIDMONTH-CASHGAP")
                        + once("2026-09-29", 19_000_000, "월중 지출 회수",
                               "CASE-09-MIDMONTH-CASHGAP-IN")),
        },
        {
            "caseId": "CASE-10-RESERVE-BREACH", "kind": "SCENARIO",
            "title": "최소 유지 잔액 위반",
            "requirement": "FR-BT-002",
            "description": "잔액이 0원 이상이지만 최소 유지 잔액 미만으로 내려간다. 음수가 아니므로 Cash Gap 이 아니다",
            "entries": (once("2026-09-04", -17_500_000, "예비비 소진",
                             "CASE-10-RESERVE-BREACH")
                        + once("2026-09-29", 17_500_000, "예비비 회수",
                               "CASE-10-RESERVE-BREACH-IN")),
        },
        {
            "caseId": "CASE-13A-RECOVERED", "kind": "SCENARIO",
            "title": "기간 내 회복",
            "requirement": "FR-BT-002",
            "description": "2026-10 에 9,000,000원 지출 후 2027-01~03 에 3,500,000원씩 회수한다",
            "entries": (once("2026-10-01", -9_000_000, "선투자", "CASE-13A-RECOVERED")
                        + monthly(date(2027, 1, 1), 3, 10, 3_500_000,
                                  "투자 회수", "CASE-13A-RECOVERED-IN")),
        },
        {
            "caseId": "CASE-13B-NOT-RECOVERED", "kind": "SCENARIO",
            "title": "기간 내 미회복",
            "requirement": "FR-BT-002",
            "description": "2026-10 에 30,000,000원을 지출하고 회수 계획이 없다",
            "entries": once("2026-10-01", -30_000_000, "회수 없는 지출",
                            "CASE-13B-NOT-RECOVERED"),
        },
    ]


def invariant_cases(pos_rows, settlements, history_tx) -> list[dict]:
    """Raw 데이터가 지켜야 하는 불변식. Engine 이 아니라 데이터 자체가 답이다."""
    settlement_gross = sum(r["grossAmount"] for r in settlements)
    settlement_deduction = sum(r["deductionAmount"] for r in settlements)
    settlement_net = sum(r["expectedNetAmount"] for r in settlements)

    cancel_total = sum(r["cancelAmount"] for r in pos_rows)
    refund_total = sum(r["refundAmount"] for r in pos_rows)

    delayed = next(r for r in settlements if r["delayed"])
    normal_pay = date.fromisoformat(delayed["salesPeriodStart"]) + timedelta(days=9)

    interest_rows = [t for t in history_tx if t["category"] == "대출이자"]
    principal_rows = [t for t in history_tx if t["category"] == "대출원금"]

    duplicate_entry = {"date": "2026-10-10", "amount": -2_600_000, "origin": "SCENARIO",
                       "label": "채용 인건비", "sourceRecordId": "CASE-11-DUP-01"}

    return [
        {
            "caseId": "CASE-06-NO-DOUBLE-FEE", "kind": "INVARIANT",
            "title": "수수료 중복 방지", "requirement": "FR-BT-002",
            "description": "정산 수수료는 정산 레코드의 공제로만 존재한다. 별도 수수료 출금 거래를 만들지 않는다",
            "assertions": {
                "settlementGrossTotal": settlement_gross,
                "settlementDeductionTotal": settlement_deduction,
                "settlementNetTotal": settlement_net,
                "feeWithdrawalTransactionCount": 0,
            },
        },
        {
            "caseId": "CASE-07-POS-CANCEL-REFUND", "kind": "INVARIANT",
            "title": "POS 취소·환불", "requirement": "FR-BT-002",
            "description": "순매출 = 총매출 - 취소 - 환불. 취소·환불을 별도 지출로 다시 빼지 않는다",
            "assertions": {
                "cancelTotal": cancel_total,
                "refundTotal": refund_total,
                "rowsWithCancel": sum(1 for r in pos_rows if r["cancelAmount"] > 0),
                "rowsWithRefund": sum(1 for r in pos_rows if r["refundAmount"] > 0),
            },
        },
        {
            "caseId": "CASE-08-SETTLEMENT-DELAY", "kind": "INVARIANT",
            "title": "정산 지연", "requirement": "FR-BT-002",
            "description": "정산사 사정으로 입금이 밀려도 매출 기간과 예정 금액은 바뀌지 않는다",
            "assertions": {
                "delayedSourceRecordId": delayed["sourceRecordId"],
                "salesPeriodStart": delayed["salesPeriodStart"],
                "salesPeriodEnd": delayed["salesPeriodEnd"],
                "normalSettlementDate": normal_pay.isoformat(),
                "actualSettlementDate": delayed["expectedSettlementDate"],
                "delayDays": delayed["delayDays"],
                "expectedNetAmount": delayed["expectedNetAmount"],
                "delayedSettlementCount": sum(1 for r in settlements if r["delayed"]),
            },
        },
        {
            "caseId": "CASE-11-DUPLICATE-CARD-ENTRY", "kind": "INVARIANT",
            "title": "같은 카드 중복 지정", "requirement": "FR-BT-002",
            "description": "같은 카드가 같은 실행 월에 두 번 지정돼도 Twin 입력에는 한 번만 들어간다. "
                           "FR-BT-002 의 '기준월 중복'(기준월 실제 누적 + 잔여 예상 결합) 자체는 "
                           "아래 unmetRequirements 참조",
            "assertions": {
                "declaredEntries": [duplicate_entry, dict(duplicate_entry)],
                "expectedDedupedEntries": [duplicate_entry],
                "dedupeKey": "sourceRecordId",
            },
        },
        {
            "caseId": "CASE-12-LOAN-PRINCIPAL-INTEREST", "kind": "INVARIANT",
            "title": "부채 원금·이자", "requirement": "FR-BT-002",
            "description": "상환액을 원금과 이자로 나눠 남긴다. 합계는 매월 같고 원금 비중이 커진다",
            "assertions": {
                "repaymentCount": len(principal_rows),
                "monthlyRepaymentAmount": LOAN_REPAYMENT_AMOUNT,
                "interestTotal": sum(t["amount"] for t in interest_rows),
                "principalTotal": sum(t["amount"] for t in principal_rows),
                "openingOutstanding": LOAN_OPENING_OUTSTANDING,
                "closingOutstanding": LOAN_OPENING_OUTSTANDING
                                      - sum(t["amount"] for t in principal_rows),
                "firstMonthInterest": interest_rows[0]["amount"] if interest_rows else 0,
                "lastMonthInterest": interest_rows[-1]["amount"] if interest_rows else 0,
            },
        },
    ]


# ────────────────────────────────────────────────────────────
# 계산 근거 문서 (FR-BT-002 '계산 근거')

def write_notes(out_dir: Path, baseline: dict, results: list[dict],
                pos_rows, settlements, history_tx, opening_balance: int) -> None:
    """사람이 손으로 검산할 수 있는 산식을 남긴다.

    42개 구간 × 14개 사례를 전부 손으로 적는 것은 불가능하므로, 규칙과 대표 전개를 적고
    헤드라인 수치를 유도한다. 이 문서로 검산되지 않는 값은 골든으로 쓰지 않는다.
    """
    sample_day = date(2026, 3, 6)  # 금요일, 영업일
    card_gross = gross_sales(sample_day, "CARD")

    sample_week = date(2026, 3, 9)  # 지연되지 않은 평범한 주
    sample_settlement = next(r for r in settlements
                             if r["sourceRecordId"] == "stl-card-" + sample_week.isoformat())

    first_interest = next(t for t in history_tx if t["category"] == "대출이자")
    delayed = next(r for r in settlements if r["delayed"])

    lines = []
    add = lines.append

    add("# 골든 정답 계산 근거")
    add("")
    add("Seed 버전 `%s` · 생성 규칙 `%s`" % (SEED_VERSION, GENERATOR_RULE_VERSION))
    add("")
    add("> **이 문서는 생성기가 만든다.** 규칙과 전개를 기계적으로 옮긴 것이라 그 자체로는")
    add("> 독립된 근거가 아니다. 사람이 손으로 계산한 검산은 `hand-check.md` 에 따로 있고,")
    add("> 테스트는 그 값을 리터럴로 단언한다 (FR-BT-003).")
    add("")
    add("여기 값은 Java Engine 을 호출하지 않고 `generate_seed.py` 가 계산했다.")
    add("골든과 Engine 이 어긋나면 골든 파일을 고치지 않고 요구사항 → 산식 → 구현 순으로 재검토한다.")
    add("")
    add("전부 합성 데이터다. 실제 점포 성능이 아니며 3개월 검증으로 12개월 정확도를 주장하지 않는다")
    add("(FR-BT-004, FR-BT-008).")
    add("")

    add("## 1. 매출 산식")
    add("")
    add("```")
    add("총매출(일, 결제수단) = round100( 기준일매출 x 요일보정 x 계절보정 x 일자변동 // 1,000,000 )")
    add("round100(x) = ((x + 50) // 100) x 100        # 100원 단위 HALF_UP")
    add("일자변동    = 100 + ((일 x 7 + 월 x 3) mod 11) - 5   # 95~105, 난수 아님 (NFR-001)")
    add("```")
    add("")
    add("나눗셈은 `//`(내림) 으로 하고 마지막 `round100` 만 HALF_UP 이다. 모든 중간값이 정수라")
    add("금액이 원 단위 정수로 유지된다 (FR-NORM-003).")
    add("")
    add("휴무일(월요일 정기휴무 + `calendar.json` 의 `closedDates`)은 0원이다. 영업일 판정은 그 파일만 본다.")
    add("")
    add("**전개 예시 — %s (금요일, 카드)**" % sample_day.isoformat())
    add("")
    add("| 항목 | 값 |")
    add("| --- | --- |")
    add("| 기준일매출 (CARD) | %s |" % f"{BASE_DAILY_SALES['CARD']:,}")
    add("| 요일보정 (금) | %d%% |" % WEEKDAY_FACTOR[sample_day.weekday()])
    add("| 계절보정 (%d월) | %d%% |" % (sample_day.month, MONTH_FACTOR[sample_day.month]))
    add("| 일자변동 | %d%% |" % ripple(sample_day))
    add("| 곱 // 1,000,000 | %s |" % f"{BASE_DAILY_SALES['CARD'] * WEEKDAY_FACTOR[sample_day.weekday()] * MONTH_FACTOR[sample_day.month] * ripple(sample_day) // 1_000_000:,}")
    add("| **round100 결과** | **%s원** |" % f"{card_gross:,}")
    add("")
    add("취소는 카드 8·19일에 총매출의 4%, 환불은 배달 12·26일에 총매출의 6% 다")
    add("(FR-BT-002 'POS 취소·환불'). 순매출 = 총매출 - 취소 - 환불이며 취소·환불을 지출로 다시 빼지 않는다.")
    add("")

    add("## 2. 정산 산식")
    add("")
    add("POS 매출은 그대로 현금 유입이 되지 않는다 (BR-001). 카드·간편결제는 주 단위, 배달은 월 2회 정산된다.")
    add("")
    add("```")
    add("카드   공제 = round100(순매출합 x 210 // 10,000)               # 2.10%")
    add("       입금일 = 매출주 월요일 + 9일")
    add("배달   공제 = 중개이용료 6.80% + 결제정산이용료 3.00% + 배달비 9.00%  (각각 round100 후 합)")
    add("       입금일 = 반달 종료일 + 5일")
    add("실입금 = 총액 - 공제")
    add("```")
    add("")
    add("**공제는 정산 레코드 안에만 있다.** 별도의 '수수료' 출금 거래를 만들지 않는다 —")
    add("만들면 수수료가 두 번 빠진다 (FR-BT-002 '수수료 중복 방지').")
    add("")
    add("Raw 정산에는 **매출 기간이 역사 구간 안에서 끝난 건만** 넣는다. 기간이 걸쳐 있으면")
    add("그 총액에 아직 일어나지 않은 매출이 섞여 기준일 시점 Adapter 가 줄 수 없는 값이 된다.")
    add("")
    add("**전개 예시 — 카드 정산 %s~%s**" % (sample_settlement["salesPeriodStart"],
                                            sample_settlement["salesPeriodEnd"]))
    add("")
    add("| 항목 | 값 |")
    add("| --- | --- |")
    add("| 순매출 합계 (카드+간편결제) | %s원 |" % f"{sample_settlement['grossAmount']:,}")
    add("| 공제 2.10%% | %s원 |" % f"{sample_settlement['deductionAmount']:,}")
    add("| **실입금** | **%s원** |" % f"{sample_settlement['expectedNetAmount']:,}")
    add("| 입금일 | %s |" % sample_settlement["expectedSettlementDate"])
    add("")
    add("**정산 지연 사례 (FR-BT-002)** — `%s` 1건만 %d일 밀린다."
        % (delayed["sourceRecordId"], delayed["delayDays"]))
    add("정상 입금일 `%s` → 실제 입금일 `%s`. 매출 기간과 예정 금액(%s원)은 바뀌지 않는다."
        % ((date.fromisoformat(delayed["salesPeriodStart"]) + timedelta(days=9)).isoformat(),
           delayed["expectedSettlementDate"], f"{delayed['expectedNetAmount']:,}"))
    add("")

    add("## 3. 비용 산식")
    add("")
    add("| 항목 | 일자 | 금액 |")
    add("| --- | --- | --- |")
    add("| 인건비 | 매월 10일 | %s원 |" % f"{PAYROLL:,}")
    add("| 임대료 | 매월 25일 | %s원 |" % f"{RENT:,}")
    add("| 공과금 | 매월 15일 | %s원 (여름 6~8월 +380,000 · 겨울 12~2월 +290,000) |" % f"{UTILITY_BASE:,}")
    add("| 기타 고정비 | 매월 18일 | %s원 |" % f"{OTHER_FIXED:,}")
    add("| 원재료 | 매월 20일 / 다음 달 5일 | 직전 반달 순매출 x 원가율 |")
    add("| 대출 상환 | 매월 20일 | %s원 (이자 + 원금) |" % f"{LOAN_REPAYMENT_AMOUNT:,}")
    add("")
    add("원가율은 %d%% 이고 **%s 부터 %d%%** 로 오른다 (FR-BT-002 '원재료 사용량·단가 변화')."
        % (MATERIAL_RATE_BEFORE, MATERIAL_RATE_CHANGE_FROM.isoformat(), MATERIAL_RATE_AFTER))
    add("역사 구간 첫 달(2025-09)은 직전 반달 자료가 없어 원재료 지출이 1회만 발생한다.")
    add("")
    add("**대출 원금·이자 분리 (FR-BT-002)**")
    add("")
    add("```")
    add("이자 = round100(잔액 x 485 // (10,000 x 12))    # 연 4.85%, 내림 후 100원 HALF_UP")
    add("원금 = %s - 이자" % f"{LOAN_REPAYMENT_AMOUNT:,}")
    add("```")
    add("")
    add("첫 달: 잔액 %s원 → 이자 %s원 → 원금 %s원."
        % (f"{LOAN_OPENING_OUTSTANDING:,}", f"{first_interest['amount']:,}",
           f"{LOAN_REPAYMENT_AMOUNT - first_interest['amount']:,}"))
    add("합계는 매월 같고 원금 비중이 커진다. 현금 잔액과 부채 잔액은 상계하지 않는다 (BR-031).")
    add("")

    def axis_rows(axis: dict) -> list[str]:
        rows = []
        for p in axis["timeline"]:
            label = p["date"][:7] if p["granularity"] == "MONTHLY" else p["date"]
            rows.append("| %s | %s | %s | %s | %s |"
                        % (label, f"{p['openingBalance']:,}", f"{p['inflow']:,}",
                           f"{p['outflow']:,}", f"{p['closingBalance']:,}"))
        return rows

    def judgement_rows(axis: dict) -> list[str]:
        rows = ["| 항목 | 값 | 근거 |", "| --- | --- | --- |"]
        rows.append("| 최저 잔액 | %s원 (%s) | FR-SIM-007 — 같은 값이면 가장 이른 구간 |"
                    % (f"{axis['lowestPoint']['closingBalance']:,}", axis["lowestPoint"]["date"]))
        rows.append("| 안전마진 | %s원 | 최저 잔액 - 최소 유지 잔액 |"
                    % f"{axis['safetyMargin']['amount']:,}")
        if axis["cashGap"]:
            rows.append("| Cash Gap 시작 | %s | BR-005 — 종료 잔액이 음수인 첫 구간 |"
                        % axis["cashGap"]["firstOccurredOn"])
            rows.append("| 최대 부족액 | %s원 | FR-SIM-008 — 최저 잔액의 절댓값 |"
                        % f"{axis['cashGap']['maximumShortfall']:,}")
            rows.append("| 회복 시점 | %s | FR-SIM-010 |"
                        % (axis["cashGap"]["recoveredOn"] or "기간 내 회복 없음"))
        else:
            rows.append("| Cash Gap | 없음 | BR-005 |")
        if axis["reserveBreach"]:
            rows.append("| 최소 유지 잔액 위반 시작 | %s | BR-006 — 0원 이상이지만 기준 미만인 첫 구간 |"
                        % axis["reserveBreach"]["firstOccurredOn"])
            rows.append("| 위반 회복 시점 | %s | FR-SIM-010 |"
                        % (axis["reserveBreach"]["recoveredOn"] or "기간 내 회복 없음"))
        else:
            rows.append("| 최소 유지 잔액 위반 | 없음 | BR-006 |")
        return rows

    add("## 4. Baseline 골든 정답")
    add("")
    add("**축을 두 개 만든다. 이어 붙이지 않는다** (FR-SIM-003, FR-TWIN-007).")
    add("")
    add("| 축 | 구간 | 기간 |")
    add("| --- | --- | --- |")
    add("| 일단위 | %d개 | %s ~ %s |"
        % (len(baseline["daily"]["timeline"]),
           baseline["daily"]["periodStart"], baseline["daily"]["periodEnd"]))
    add("| 월단위 | %d개 | %s ~ %s (기준월 포함) |"
        % (len(baseline["monthly"]["timeline"]),
           baseline["monthly"]["periodStart"], baseline["monthly"]["periodEnd"]))
    add("")
    add("일단위 30일 뒤에 월단위 12개월을 붙이면 13개월이 된다. FR-TWIN-007 인수조건이")
    add("`2026-09 기준이면 2026-09~2027-08 의 12칸` 이라고 못박고 있다.")
    add("")
    add("```")
    add("시작 잔액 = 현금성 계좌 2개의 %s 종료 잔액 합 = %s원"
        % (HISTORY_END.isoformat(), f"{opening_balance:,}"))
    add("최소 유지 잔액 = %s원" % f"{MINIMUM_RESERVE:,}")
    add("구간 종료 잔액 = 구간 시작 잔액 + 유입 - 유출")
    add("```")
    add("")
    add("### 4-1. 월단위 축 (%s ~ %s)"
        % (baseline["monthly"]["periodStart"], baseline["monthly"]["periodEnd"]))
    add("")
    add("| 구간 | 시작 잔액 | 유입 | 유출 | 종료 잔액 |")
    add("| --- | ---: | ---: | ---: | ---: |")
    lines.extend(axis_rows(baseline["monthly"]))
    add("")
    lines.extend(judgement_rows(baseline["monthly"]))
    add("")
    add("### 4-2. 일단위 축 (%s ~ %s)"
        % (baseline["daily"]["periodStart"], baseline["daily"]["periodEnd"]))
    add("")
    add("| 구간 | 시작 잔액 | 유입 | 유출 | 종료 잔액 |")
    add("| --- | ---: | ---: | ---: | ---: |")
    lines.extend(axis_rows(baseline["daily"]))
    add("")
    lines.extend(judgement_rows(baseline["daily"]))
    add("")
    add("Cash Gap 과 최소 유지 잔액 위반은 **따로** 판정한다. 잔액이 음수인 구간은 위반이 아니라")
    add("Cash Gap 이다 — 최소 유지 잔액 위반은 `0원 이상이지만 기준 미만` 이다 (FR-SIM-006).")
    add("")

    add("## 5. 필수 사례 (FR-BT-002)")
    add("")
    add("`SCENARIO` 는 Decision Card 가 만든 추가 현금흐름을 Baseline 에 더해 두 축을 다시 계산한 것이고,")
    add("`INVARIANT` 는 Raw 데이터 자체가 지켜야 하는 불변식이다.")
    add("모든 사례 ID 는 `scenario-inputs.json` · `scenario-results.json` · 이 문서 세 곳에 함께 있다.")
    add("")
    add("| 사례 ID | 종류 | 내용 | 월단위 판정 | 일단위 판정 |")
    add("| --- | --- | --- | --- | --- |")
    by_id = {r["caseId"]: r for r in results}
    for case in scenario_cases() + invariant_cases(pos_rows, settlements, history_tx):
        result = by_id[case["caseId"]]
        if case["kind"] == "SCENARIO":
            def summarise(axis: dict) -> str:
                gap = axis["cashGap"]
                text = "최저 %s원 (%s)" % (
                    f"{axis['lowestPoint']['closingBalance']:,}", axis["lowestPoint"]["date"])
                if gap:
                    text += " · Gap %s→%s" % (
                        gap["firstOccurredOn"],
                        gap["recoveredOn"] if gap["recoveredOn"] else "미회복")
                else:
                    text += " · Gap 없음"
                return text
            add("| `%s` | %s | %s | %s | %s |"
                % (case["caseId"], case["kind"], case["description"],
                   summarise(result["monthly"]), summarise(result["daily"])))
        else:
            summary = " · ".join(
                "%s=%s" % (k, v) for k, v in list(result["assertions"].items())[:3]
                if not isinstance(v, (list, dict)))
            add("| `%s` | %s | %s | %s | — |"
                % (case["caseId"], case["kind"], case["description"], summary))
    add("")
    add("**덮지 못한 것** — FR-BT-002 의 `기준월 중복`(기준월 실제 누적 + 잔여 예상의 중복 없는 결합)은")
    add("기준일이 월중이어야 재현된다. 이 Fixture 의 기준일은 월초라 실제 누적이 0 이다.")
    add("`scenario-inputs.json` 의 `unmetRequirements` 와 OQ-021 에 기록돼 있다.")
    add("")
    add("> 이 문서는 생성기가 만든다. 사람이 손으로 계산한 검산은 `hand-check.md` 에 따로 있고,")
    add("> 테스트는 그 값을 리터럴로 단언한다 (FR-BT-003).")
    add("")

    add("## 6. 이 Fixture 를 고칠 때")
    add("")
    add("공개된 버전 디렉터리는 덮어쓰지 않는다. 값 정정은 PATCH, 사례 추가는 MINOR,")
    add("Schema 파괴 변경은 MAJOR 로 새 디렉터리를 만든다. `manifest.json` 의 해시가 검증을 강제한다.")
    add("")

    (out_dir / "golden").mkdir(parents=True, exist_ok=True)
    (out_dir / "golden" / "calculation-notes.md").write_text(
        "\n".join(lines), encoding="utf-8", newline="\n")


# ────────────────────────────────────────────────────────────
# 조립

ALL_END = date(2027, 8, 31)  # 월단위 축의 마지막 날 (기준월 2026-09 포함 12개월)


def origin_of(tx: dict, settlement_period_end: dict[str, str]) -> str:
    """BR-002 — 정산 예정은 EXPECTED, 아직 근거 매출이 없는 계획값은 PLANNED.

    이미 일어난 매출에서 나올 입금은 '확정 예상'이고, 앞으로 팔아야 생기는 입금은
    '계획'이다. 둘을 같은 값으로 합치면 화면이 예상과 계획을 구분할 수 없다.
    """
    record = tx["sourceRecordId"]
    if record.startswith("planned-"):
        return "PLANNED"
    if record.startswith("tx-stl-"):
        period_end = settlement_period_end.get(record[len("tx-"):])
        return "EXPECTED" if period_end and period_end <= HISTORY_END.isoformat() else "PLANNED"
    if record.startswith("tx-cash-"):
        week = date.fromisoformat(record[len("tx-cash-"):])
        return "EXPECTED" if (week + timedelta(days=6)) <= HISTORY_END else "PLANNED"
    return "PLANNED"


def month_key(iso: str) -> str:
    return iso[:7]


def build_expected_metrics(pos_rows, settlements, history_tx) -> dict:
    """월별 집계. 정규화·Twin 결과를 사람이 눈으로 검산할 수 있는 최소 단위다."""
    months: dict[str, dict] = {}

    def bucket(key: str) -> dict:
        return months.setdefault(key, {
            "posGrossSales": 0, "posCancel": 0, "posRefund": 0, "posNetSales": 0,
            "posNetSalesByMethod": {"CARD": 0, "CASH": 0, "EASY_PAY": 0, "DELIVERY_APP": 0},
            "businessDays": 0,
            "bankInflow": 0, "bankOutflow": 0, "netCashflow": 0,
        })

    counted_days = set()
    for row in pos_rows:
        key = month_key(row["salesDate"])
        b = bucket(key)
        b["posGrossSales"] += row["grossSalesAmount"]
        b["posCancel"] += row["cancelAmount"]
        b["posRefund"] += row["refundAmount"]
        b["posNetSales"] += row["netSalesAmount"]
        b["posNetSalesByMethod"][row["paymentMethod"]] += row["netSalesAmount"]
        if row["businessDay"] and row["salesDate"] not in counted_days:
            counted_days.add(row["salesDate"])
            b["businessDays"] += 1

    for tx in history_tx:
        b = bucket(month_key(tx["occurredDate"]))
        if tx["direction"] == "IN":
            b["bankInflow"] += tx["amount"]
        else:
            b["bankOutflow"] += tx["amount"]

    for b in months.values():
        b["netCashflow"] = b["bankInflow"] - b["bankOutflow"]

    closing = {}
    per_account = {}
    for tx in history_tx:
        per_account.setdefault(tx["externalAccountId"], {})[month_key(tx["occurredDate"])] = \
            tx["balanceAfter"]
    for account, by_month in per_account.items():
        closing[account] = dict(sorted(by_month.items()))

    return {
        "note": "역사 구간(2025-09~2026-08) 집계다. 시연용 합성 데이터이며 실제 점포 성능이 아니다.",
        "monthly": dict(sorted(months.items())),
        "monthEndBalanceByAccount": closing,
        "totals": {
            "posGrossSales": sum(b["posGrossSales"] for b in months.values()),
            "posNetSales": sum(b["posNetSales"] for b in months.values()),
            "bankInflow": sum(b["bankInflow"] for b in months.values()),
            "bankOutflow": sum(b["bankOutflow"] for b in months.values()),
            "netCashflow": sum(b["netCashflow"] for b in months.values()),
            "settlementCount": len(settlements),
            "posRowCount": len(pos_rows),
            "bankTransactionCount": len(history_tx),
        },
    }


def build_normalized_events(history_tx, settlements) -> dict:
    """정규화 기대 결과 — Raw 를 현금흐름 사건으로 바꾼 것.

    상태값은 CLAUDE.md §14 의 OBSERVED / EXPECTED / PLANNED 를 그대로 쓴다.
    """
    events = []
    for tx in history_tx:
        events.append({
            "date": tx["occurredDate"],
            "amount": tx["amount"] if tx["direction"] == "IN" else -tx["amount"],
            "status": "OBSERVED",
            "source": "BANK_TRANSACTION",
            "sourceRecordId": tx["sourceRecordId"],
            "accountId": tx["externalAccountId"],
            "description": tx["description"],
        })
    for row in settlements:
        # 역사 구간 안에서 팔았지만 아직 입금되지 않은 정산 — 확정 예상이다 (BR-002)
        if row["expectedSettlementDate"] > HISTORY_END.isoformat():
            events.append({
                "date": row["expectedSettlementDate"],
                "amount": row["expectedNetAmount"],
                "status": "EXPECTED",
                "source": "SETTLEMENT",
                "sourceRecordId": row["sourceRecordId"],
                "accountId": ACC_MAIN,
                "description": ("카드정산 입금 예정" if row["paymentChannel"] == "CARD"
                                else "배달정산 입금 예정"),
            })
    for iso, amount, title, _category in PLANNED_EXPENSES:
        events.append({
            "date": iso,
            "amount": -amount,
            "status": "PLANNED",
            "source": "PLANNED_EXPENSE",
            "sourceRecordId": planned_expense_id(iso),
            "accountId": ACC_MAIN,
            "description": title,
        })
    events.sort(key=lambda e: (e["date"], e["sourceRecordId"]))
    return {
        "period": {"start": HISTORY_START.isoformat(), "end": HISTORY_END.isoformat()},
        "note": "OBSERVED 는 계좌에서 실제로 일어난 입출금, EXPECTED 는 정산 예정, "
                "PLANNED 는 사용자가 등록한 예정 지출이다 (BR-002).",
        "events": events,
    }


def write_json(path: Path, payload) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    text = json.dumps(payload, ensure_ascii=False, indent=2, sort_keys=False)
    path.write_text(text + "\n", encoding="utf-8", newline="\n")


def sha256_of(path: Path) -> str:
    return hashlib.sha256(path.read_bytes()).hexdigest()


def generate(out_dir: Path) -> None:
    if out_dir.exists():
        shutil.rmtree(out_dir)
    out_dir.mkdir(parents=True)

    # 1) Raw — 역사 구간 + 계획 구간을 한 번에 만들고 나눈다.
    #    계획 구간 POS 는 raw 가 아니라 예측이므로 Fixture 의 raw 에 넣지 않는다.
    pos_all = build_pos_rows(HISTORY_START, ALL_END)
    settlements_all = build_settlements(pos_all)
    tx_all = apply_running_balance(
        build_transactions(pos_all, settlements_all, HISTORY_START, ALL_END))

    pos_history = [r for r in pos_all if r["salesDate"] <= HISTORY_END.isoformat()]
    # 매출 기간이 역사 구간 안에서 끝난 정산만 Raw 에 넣는다.
    # salesPeriodStart 로 자르면 08-31 시작 주(08-31~09-06)가 들어오는데,
    # 그 총액은 전부 09-01 이후 예측 매출이라 2026-08-31 시점 Adapter 가 줄 수 없다.
    settlements_history = [r for r in settlements_all
                           if r["salesPeriodEnd"] <= HISTORY_END.isoformat()]
    tx_history = [t for t in tx_all if t["occurredDate"] <= HISTORY_END.isoformat()]
    tx_future = [t for t in tx_all if t["occurredDate"] >= PLANNING_BASE_DATE.isoformat()]

    write_json(out_dir / "calendar.json", {
        "note": "시연용 고정 달력이다. 공휴일 정본이 아니며 이 Fixture 안에서만 쓴다. "
                "영업일 계산은 이 파일만 참조한다.",
        "timeZone": TIME_ZONE,
        "weeklyClosedDay": "MONDAY",
        "closedDates": [{"date": d, "reason": r} for d, r in sorted(CLOSED_DATES.items())],
    })

    write_json(out_dir / "raw" / "accounts.json", {
        "storeCode": STORE_CODE,
        "cashAccounts": [
            {"externalAccountId": ACC_MAIN, "accountNumber": ACC_NUMBERS[ACC_MAIN],
             "bankCode": "999", "bankName": "앞서가게 시연은행", "accountType": "CHECKING",
             "label": "주거래", "openingBalance": OPENING_BALANCE[ACC_MAIN],
             "openedAt": "2023-04-11", "currency": "KRW"},
            {"externalAccountId": ACC_RESERVE, "accountNumber": ACC_NUMBERS[ACC_RESERVE],
             "bankCode": "999", "bankName": "앞서가게 시연은행", "accountType": "SAVINGS",
             "label": "여유자금", "openingBalance": OPENING_BALANCE[ACC_RESERVE],
             "openedAt": "2024-02-20", "currency": "KRW"},
        ],
        "loanAccounts": [
            {"externalLoanId": LOAN_ID, "productName": "소상공인 운전자금 대출",
             "openingOutstanding": LOAN_OPENING_OUTSTANDING,
             "interestRate": "4.850000", "maturityAt": "2029-08-31",
             "repaymentDay": LOAN_REPAYMENT_DAY,
             "repaymentAmount": LOAN_REPAYMENT_AMOUNT, "repaymentType": "원리금균등"},
        ],
        "note": "계좌번호는 시연용 더미다. 실제 계좌가 아니며 정규화 결과에는 마스킹 값만 남는다 (NFR-006).",
    })

    write_json(out_dir / "raw" / "pos-sales.json",
               {"storeCode": STORE_CODE, "rows": pos_history})
    write_json(out_dir / "raw" / "settlements.json", {"rows": settlements_history})
    write_json(out_dir / "raw" / "bank-transactions.json", {"transactions": tx_history})
    write_json(out_dir / "raw" / "planned-expenses.json", {
        "note": "Adapter 가 제공하는 값이 아니라 사용자가 등록하는 예정 지출이다 (상태 PLANNED).",
        "rows": [{"sourceRecordId": planned_expense_id(iso), "dueDate": iso, "amount": amount,
                  "title": title, "category": category, "status": "PLANNED"}
                 for iso, amount, title, category in PLANNED_EXPENSES],
    })

    write_json(out_dir / "normalized" / "cash-flow-events.json",
               build_normalized_events(tx_history, settlements_history))

    # 2) Twin — 계획 구간의 현금흐름. 금액은 부호를 붙여 둔다.
    settlement_period_end = {r["sourceRecordId"]: r["salesPeriodEnd"] for r in settlements_all}
    twin_entries = [{
        "date": t["occurredDate"],
        "amount": t["amount"] if t["direction"] == "IN" else -t["amount"],
        "origin": origin_of(t, settlement_period_end),
        "label": t["description"],
        "sourceRecordId": t["sourceRecordId"],
    } for t in tx_future]
    twin_entries.sort(key=lambda e: (e["date"], e["origin"], e["amount"]))

    closing_by_account = {}
    for t in tx_history:
        closing_by_account[t["externalAccountId"]] = t["balanceAfter"]
    for account, opening in OPENING_BALANCE.items():
        closing_by_account.setdefault(account, opening)
    opening_balance = sum(closing_by_account.values())

    principal_paid = sum(t["amount"] for t in tx_history if t["category"] == "대출원금")

    write_json(out_dir / "golden" / "financial-twin.json", {
        "storeId": STORE_ID,
        "twinVersion": TWIN_VERSION,
        "asOfDate": HISTORY_END.isoformat(),
        "baseDate": PLANNING_BASE_DATE.isoformat(),
        "openingBalance": opening_balance,
        "minimumReserve": MINIMUM_RESERVE,
        "cashAccountClosingBalances": dict(sorted(closing_by_account.items())),
        "loanOutstanding": LOAN_OPENING_OUTSTANDING - principal_paid,
        "note": "현금과 부채는 상계하지 않는다 (BR-031). openingBalance 는 현금성 계좌 합계다.",
        "entries": twin_entries,
    })

    # 3) 골든 정답 — Baseline 과 시나리오. 두 축을 따로 계산한다 (FR-SIM-003).
    def both_axes(extra: list[dict]) -> dict:
        entries = twin_entries + extra
        return {
            "daily": run_engine(opening_balance, MINIMUM_RESERVE, entries,
                                daily_buckets(PLANNING_BASE_DATE)),
            "monthly": run_engine(opening_balance, MINIMUM_RESERVE, entries,
                                  monthly_buckets(PLANNING_BASE_DATE)),
        }

    baseline = both_axes([])
    write_json(out_dir / "golden" / "baseline-result.json", {
        "engineContract": {
            "baseDate": PLANNING_BASE_DATE.isoformat(),
            "dailyDays": PLANNING_DAILY_DAYS,
            "monthlyMonths": PLANNING_MONTHLY_MONTHS,
            "note": "두 축을 같은 입력으로 따로 계산한다. 일단위 30일 뒤에 월단위 12개월을 "
                    "이어 붙이지 않는다 — 그러면 13개월이 된다 (FR-SIM-003, FR-TWIN-007).",
        },
        "note": "Java Engine 출력을 복사하지 않았다. generate_seed.py 가 같은 규칙을 "
                "독립적으로 구현해 계산한 값이다 (FR-BT-003). 손검산은 calculation-notes.md.",
        **baseline,
    })

    scenarios = scenario_cases()
    invariants = invariant_cases(pos_history, settlements_history, tx_history)

    write_json(out_dir / "golden" / "scenario-inputs.json", {
        "baseDate": PLANNING_BASE_DATE.isoformat(),
        # 덮지 못한 요구사항을 숨기지 않는다. 사례 목록만 보면 "전부 덮었다" 로 읽히기 때문이다.
        "unmetRequirements": [{
            "requirement": "FR-BT-002",
            "case": "기준월 중복",
            "reason": "기준월 실제 누적 + 잔여 예상의 중복 없는 결합을 검증하려면 기준일이 월중이어야 "
                      "한다. 이 Fixture 의 기준일은 2026-09-01 이라 기준월 실제 누적이 0 이고 "
                      "중복이 발생할 수 없다. CASE-11 은 같은 카드 중복 지정만 다룬다.",
            "openQuestion": "OQ-021",
        }],
        "cases": scenarios + invariants,
    })

    results = []
    for case in scenarios:
        results.append({
            "caseId": case["caseId"],
            "kind": "SCENARIO",
            **{axis: {k: outcome[k] for k in
                      ("lowestPoint", "safetyMargin", "cashGap", "reserveBreach")}
               for axis, outcome in both_axes(case["entries"]).items()},
        })
    for case in invariants:
        results.append({"caseId": case["caseId"], "kind": "INVARIANT",
                        "assertions": case["assertions"]})

    write_json(out_dir / "golden" / "scenario-results.json", {"cases": results})
    write_json(out_dir / "golden" / "expected-metrics.json",
               build_expected_metrics(pos_history, settlements_history, tx_history))

    write_notes(out_dir, baseline, results, pos_history, settlements_history, tx_history,
                opening_balance)

    # 손검산 문서는 복사만 한다. 내용을 만들지 않는다.
    if not HAND_CHECK_SOURCE.is_file():
        raise SystemExit(
            "손검산 문서가 없다: %s\n"
            "이 파일은 사람이 손으로 계산해 쓴다. 생성기가 만들면 근거와 정답이 같은 소스가 된다."
            % HAND_CHECK_SOURCE)
    (out_dir / "golden" / "hand-check.md").write_text(
        HAND_CHECK_SOURCE.read_text(encoding="utf-8"), encoding="utf-8", newline="\n")

    # 4) Manifest — 자기 자신은 해시하지 않는다 (자기 참조가 되어 계산할 수 없다)
    # Loader 가 반드시 읽는 입력. manifest 에서 한 항목이라도 빠지면 적재를 거부한다.
    required_inputs = [
        "calendar.json",
        "raw/accounts.json",
        "raw/bank-transactions.json",
        "raw/planned-expenses.json",
        "raw/pos-sales.json",
        "raw/settlements.json",
    ]

    files = []
    for path in sorted(p for p in out_dir.rglob("*") if p.is_file()):
        relative = path.relative_to(out_dir).as_posix()
        # INPUT 은 서비스 런타임이 읽는 입력, GOLDEN 은 기대 결과다.
        # Financial 운영 jar 에는 INPUT 만 넣는다 — 기대 결과가 운영 기동을 좌우하면
        # 골든을 고칠 때마다 Financial 을 재배포해야 한다.
        scope = "GOLDEN" if relative.startswith(("golden/", "normalized/")) else "INPUT"
        files.append({
            "path": relative,
            "scope": scope,
            "sha256": sha256_of(path),
            "bytes": path.stat().st_size,
        })

    write_json(out_dir / "manifest.json", {
        "seedVersion": SEED_VERSION,
        "inputSchemaVersion": INPUT_SCHEMA_VERSION,
        "generatorRuleVersion": GENERATOR_RULE_VERSION,
        "generatedBy": "infra/seed/tools/generate_seed.py",
        "period": {"start": HISTORY_START.isoformat(), "end": HISTORY_END.isoformat()},
        "timeZone": TIME_ZONE,
        "baseMonth": BASE_MONTH,
        "planningBaseDate": PLANNING_BASE_DATE.isoformat(),
        "planningDailyEnd": (PLANNING_BASE_DATE + timedelta(days=PLANNING_DAILY_DAYS - 1)).isoformat(),
        "planningMonthlyEnd": ALL_END.isoformat(),
        "storeCode": STORE_CODE,
        "disclaimer": "전부 합성 데이터다. 실제 사업자·계좌·POS 이력이 아니고 실제 점포 성능도 아니다. "
                      "adapterMode=MOCK 으로만 적재하며 REAL 이력과 섞지 않는다 (FR-DATA-021).",
        "idempotencyKey": "businessId + dataSourceId + seedVersion + sourceType + sourceRecordId",
        "requiredInputs": required_inputs,
        "files": files,
    })


def main() -> int:
    parser = argparse.ArgumentParser(description="12개월 Seed·골든 Fixture 생성")
    parser.add_argument("--verify", action="store_true",
                        help="임시 디렉터리에 다시 생성해 기존 산출물과 완전히 같은지 확인한다")
    args = parser.parse_args()

    if not args.verify:
        generate(OUT_DIR)
        print("생성 완료: %s" % OUT_DIR)
        return 0

    with tempfile.TemporaryDirectory() as tmp:
        again = Path(tmp) / SEED_VERSION
        generate(again)
        mismatched = []
        produced = {p.relative_to(again).as_posix() for p in again.rglob("*") if p.is_file()}
        committed = {p.relative_to(OUT_DIR).as_posix() for p in OUT_DIR.rglob("*") if p.is_file()}
        if produced != committed:
            print("파일 목록이 다르다: 추가=%s 누락=%s"
                  % (sorted(produced - committed), sorted(committed - produced)))
            return 1
        for rel in sorted(produced):
            if sha256_of(again / rel) != sha256_of(OUT_DIR / rel):
                mismatched.append(rel)
        if mismatched:
            print("재생성 결과가 다르다 (결정론 위반): %s" % mismatched)
            return 1
        print("재생성 결과가 %d개 파일 모두 동일하다 (NFR-001)" % len(produced))
        return 0


if __name__ == "__main__":
    sys.exit(main())
