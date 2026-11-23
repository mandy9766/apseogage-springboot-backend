# -*- coding: utf-8 -*-
"""FIN-I01(승인 기준선) 목 서버 — 배치1 E2E 전용.

Simulation Worker 가 Twin Snapshot 을 읽는 곳은 Financial 의
`GET /internal/twins/{businessId}/versions/{twinVersion}` 하나다
(`RestTwinSnapshotClient`). Financial 전체를 띄우고 12개월 기준선을 만들려면
POS·계좌 수집부터 태워야 하므로, 배치1 은 이 엔드포인트만 흉내 내고
**나머지 경로(Gateway·Kafka·Worker·Engine·DB)는 전부 진짜를 쓴다.**

계절성이 있는 12개월을 준다 — 매출이 평평하면 카드를 어느 달에 놓든 결과가
같아져서 순위 검증 자체가 무의미해진다(2026-09-21 실측에서 실제로 그랬다).

`twinVersion` 번호로 개시 잔액만 바꾼 세 가지 가게를 고른다:

| twinVersion | 개시 잔액 | 쓰는 시나리오 |
|---|---|---|
| 101 | 2,000만 | A(정상 완주) · B(축소 발동) |
| 102 |   500만 | C(유효 후보 0건) |
| 103 |   2억   | 배치2(V6 무력화 재현) 예비 |

응답 규칙은 `ApprovedBaselineInputAdapter` 가 강하게 검증한다 — 월별 합계와
`futureCash` 가 원 단위까지 맞지 않으면 통째로 거절된다. 아래 계산은 그 계약을
그대로 따른다.
"""
from __future__ import annotations

import json
from datetime import date
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

# 기준월 2026-09 ~ 2027-08. asOf 는 Instant 파서가 받는 'Z' 표기여야 한다
# (`Instant.parse`). 2026-08-31T15:00Z = 2026-09-01T00:00 KST.
AS_OF = "2026-08-31T15:00:00Z"
CONFIRMED_AT = "2026-08-31T10:00:00Z"
BASE_YEAR, BASE_MONTH = 2026, 9
ASSUMPTION_VERSION = "b1" + "0" * 62  # 64 hex — 어댑터가 형식을 본다

# 계절 타는 카페. 겨울(1·2월) 적자, 봄·여름(5·8월) 성수기.
REVENUE = [14_500_000, 16_200_000, 13_800_000, 17_100_000, 10_500_000, 9_800_000,
           13_400_000, 15_600_000, 18_800_000, 15_200_000, 17_400_000, 19_300_000]
EXPENSE = [10_200_000, 10_800_000, 10_100_000, 11_500_000, 11_200_000, 10_600_000,
           10_000_000, 10_500_000, 11_900_000, 10_900_000, 11_800_000, 12_600_000]

OPENING_BY_VERSION = {101: 20_000_000, 102: 5_000_000, 103: 200_000_000}


def month_label(index: int) -> str:
    total = (BASE_MONTH - 1) + index
    return f"{BASE_YEAR + total // 12:04d}-{total % 12 + 1:02d}"


def _day(index: int, day: int) -> str:
    label = month_label(index)
    return f"{label}-{day:02d}"


def horizon_end() -> str:
    """기준월+11 의 말일. assumptions.effectiveTo 가 이 날 이후여야 한다."""
    label = month_label(11)
    year, month = int(label[:4]), int(label[5:])
    next_month = date(year + month // 12, month % 12 + 1, 1)
    return str(date.fromordinal(next_month.toordinal() - 1))


def baseline_body(business_id: int, store_id: int, version_no: int) -> dict:
    opening = OPENING_BY_VERSION[version_no]

    # 현금 축: 매달 10일 지출, 25일 매출 입금. 월별 합계가 monthlyBaseline 과
    # 원 단위까지 같아야 한다(어댑터가 대조한다).
    future_cash = []
    for i in range(12):
        future_cash.append({"sourceKey": f"cost:{month_label(i)}", "dueDate": _day(i, 10),
                            "direction": "OUT", "amount": EXPENSE[i], "category": "OPERATING"})
        future_cash.append({"sourceKey": f"rev:{month_label(i)}", "dueDate": _day(i, 25),
                            "direction": "IN", "amount": REVENUE[i], "category": "SALES"})

    monthly = []
    for i in range(12):
        monthly.append({
            "month": month_label(i),
            "confidence": "HIGH",
            "assumptions": [],
            "dataStatus": {"revenue": "AVAILABLE", "cost": "AVAILABLE", "cash": "AVAILABLE"},
            "revenue": REVENUE[i],
            "cost": EXPENSE[i],
            "remainingCashIn": REVENUE[i],
            "remainingCashOut": EXPENSE[i],
            # monthToDate 가 0 이라 1월차도 remaining 과 같다.
            "cashIn": REVENUE[i],
            "cashOut": EXPENSE[i],
        })

    assumptions = {"schemaVersion": 1, "effectiveFrom": f"{BASE_YEAR}-{BASE_MONTH:02d}-01",
                   "effectiveTo": horizon_end(), "costs": []}

    return {
        "twinVersionId": version_no * 10,
        "versionNo": version_no,
        "businessId": business_id,
        "storeId": store_id,
        "asOf": AS_OF,
        "sourceSyncedAt": AS_OF,
        "confidenceLevel": "HIGH",
        "dataCoverageDays": 365,
        "currentCashBalance": opening,
        "limitations": [],
        "monthToDate": {"monthStartBalance": opening, "actualCashIn": 0, "actualCashOut": 0},
        "forecastBasis": {
            "asOf": AS_OF,
            "baseMonth": month_label(0),
            "assumptionVersion": ASSUMPTION_VERSION,
            "sourceScope": "POS_ONLY",
            "modelVersion": "e2e-batch1-mock-v1",
            "dataQuality": {"revenueCoverage": "AVAILABLE", "costCoverage": "AVAILABLE",
                            "cashCoverage": "AVAILABLE", "currentMonthComplete": True},
        },
        "approvedBaseline": {
            "inputVersion": 2,
            "assumptionVersion": ASSUMPTION_VERSION,
            "approvedByUserId": 7,
            "confirmedAt": CONFIRMED_AT,
            "assumptions": assumptions,
            "readiness": {"monthly": True, "daily": True, "limitations": []},
            "futureCash": future_cash,
        },
        "monthlyBaseline": monthly,
        # COST_RATE 나비효과와 MAX_REVENUE 운영손익의 분모.
        "costComponents": [{"componentId": "comp_operating"}],
        "baselineOperatingExpenseMonthly": [
            {"month": month_label(i), "amount": EXPENSE[i], "dataStatus": "AVAILABLE",
             "componentIds": ["comp_operating"], "excludedComponentIds": []}
            for i in range(12)
        ],
        "recurringFlows": [],
        "expectedFlows": [],
        "unclassifiedTransactionCount": 0,
        "unmatchedSettlementCount": 0,
    }


class Handler(BaseHTTPRequestHandler):
    def do_GET(self):  # noqa: N802 — BaseHTTPRequestHandler 규약
        parts = self.path.split("?")[0].strip("/").split("/")
        # /internal/twins/{businessId}/versions/{twinVersion}
        # /internal/system/twins/{businessId}/stores/{storeId}/versions/{twinVersion}
        try:
            if parts[:2] == ["internal", "twins"] and parts[3] == "versions":
                business, version = int(parts[2]), int(parts[4])
                store = int(self.headers.get("X-Store-Id", "0"))
            elif parts[:3] == ["internal", "system", "twins"]:
                business, store, version = int(parts[3]), int(parts[5]), int(parts[7])
            else:
                return self._send(404, {"code": "RESOURCE_NOT_FOUND"})
            if version not in OPENING_BY_VERSION:
                return self._send(404, {"code": "RESOURCE_NOT_FOUND"})
            return self._send(200, baseline_body(business, store, version))
        except (IndexError, ValueError):
            return self._send(400, {"code": "VALIDATION_ERROR"})

    def _send(self, status: int, body: dict):
        payload = json.dumps(body).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(payload)))
        self.end_headers()
        self.wfile.write(payload)

    def log_message(self, fmt, *args):
        print(f"[fin-mock] {self.address_string()} {fmt % args}")


def serve(port: int = 9099):
    server = ThreadingHTTPServer(("0.0.0.0", port), Handler)
    print(f"[fin-mock] FIN-I01 목 서버 시작 — 0.0.0.0:{port}")
    server.serve_forever()


if __name__ == "__main__":
    import sys
    serve(int(sys.argv[1]) if len(sys.argv) > 1 else 9099)
