"""Date-scoped coherent observations for the automatic-baseline local demo."""
import argparse
import hashlib
import json
from calendar import monthrange
from datetime import date, timedelta
from decimal import Decimal, ROUND_HALF_UP
from pathlib import Path
from cafe_seed_210 import build_ledger
from generate_seed_210 import encoded
from generate_seed_200 import pos_csv
import restaurant_seed

# The restaurant profile reuses every source rule; only the ledger and display names differ.
PROFILES = {
    'cafe': dict(ledger=build_ledger, storeCode='CAFE-SEED-021', insuranceTitle='카페 화재보험 갱신',
                 insuranceAmount=480000, loanRefPrefix='loan-cafe-', ruleVersion='cafe-auto-baseline-2',
                 disclaimer='합성 카페 테스트 원장. 실제 금융 이력·사용자 확인이 아닙니다.', label='Cafe'),
    'restaurant': dict(ledger=restaurant_seed.build_ledger, storeCode=restaurant_seed.STORE_CODE,
                       insuranceTitle='식당 화재보험 갱신', insuranceAmount=560000, loanRefPrefix='loan-restaurant-',
                       ruleVersion='restaurant-auto-baseline-1',
                       disclaimer='가상 식당 시연 원장. 실제 금융 이력·사용자 확인이 아닙니다.', label='Restaurant'),
}


def build(as_of, profile='cafe'):
    if not date(2026, 9, 1) <= as_of <= date(2026, 11, 1):
        raise ValueError('Supported analysis dates: 2026-09-01..2026-11-01')
    p = PROFILES[profile]
    cutoff = as_of - timedelta(days=1)
    # This separately versioned scenario retains a reconcilable late receipt.
    # The immutable 2.1.0 fixture keeps its original five-calendar-day delay.
    data = p['ledger'](observation_end=cutoff, settlement_delay_business_days=2)
    for loan in data['raw/accounts.json']['loanAccounts']:
        balance = loan['openingOutstanding']
        due = date.fromisoformat(loan['nextRepaymentAt'])
        for _ in range(120):
            interest = int((Decimal(balance) * Decimal(loan['interestRate']) / Decimal(1200)).quantize(Decimal(1), rounding=ROUND_HALF_UP))
            principal = min(balance, loan['repaymentAmount'] - interest)
            if principal <= 0:
                raise ValueError('Synthetic loan does not amortize')
            balance -= principal
            if balance == 0:
                loan['maturityAt'] = str(due)
                break
            due = (due.replace(day=1) + timedelta(days=32)).replace(day=loan['repaymentDay'])
        else:
            raise ValueError('Synthetic loan exceeds supported term')
    # These are source declarations for a synthetic business, never user consent.
    evidence = data['raw/business-evidence.json']
    year, index = divmod(as_of.year * 12 + as_of.month - 1 + 11, 12)
    horizon_end = date(year, index + 1, monthrange(year, index + 1)[1])
    evidence['cashCalendarPolicy'] = 'SYNTHETIC_WEEKEND_ONLY'
    evidence['futureScheduleCoveredThrough'] = str(horizon_end)
    evidence['documentedScheduleCoverage'] = {
        'from': str(as_of), 'through': str(horizon_end),
        'tax': 'ALL_SYNTHETIC_NOTICES_LISTED', 'loan': 'ALL_SYNTHETIC_INSTALLMENTS_LISTED',
    }
    # Explicit synthetic renewal notices, not an inferred tax/insurance forecast.
    plans = data['raw/planned-expenses.json']['rows']
    for year in range(2027, horizon_end.year + 1):
        due = date(year, 10, 15)
        if as_of <= due <= horizon_end:
            plans.append(dict(sourceRecordId=f'plan-insurance-{year}', dueDate=str(due),
                              amount=p['insuranceAmount'], title=p['insuranceTitle'], category='보험료', status='PLANNED'))
    evidence['futureOtherPayments'] = [dict(
        sourceRef=row['sourceRecordId'], dueDate=row['dueDate'], amount=row['amount'],
        sourceCategory=row['category'], category='OPERATING_COST', status=row['status'],
        recognition='ONE_TIME_ON_DUE_DATE') for row in plans]
    evidence['internalTransfers'] = [{
        'sourceRef': 'reserve-funding-2025-06-30',
        'outgoingBankRef': 'tx-transfer-OUT', 'incomingBankRef': 'tx-transfer-IN',
    }]
    for tx in data['raw/held-card-transactions.json']['transactions']:
        tx['oneTime'] = (tx['categoryId'] in ('광고비', '장비')
                         or tx['sourceRecordId'].startswith('hc-check-')
                         or tx['sourceRecordId'] == 'hc-pending-boundary')
    for row in data['raw/bank-transactions.json']['transactions']:
        if row['sourceRecordId'] in ('tx-aircon-2025-07-17', 'tx-insurance-2026-10-15') or row['sourceRecordId'].startswith('tx-misc-'):
            row['oneTime'] = True
    for row in evidence['futureLoanSchedule']['installments']:
        row['sourceRef'] = p['loanRefPrefix'] + row['dueDate']
        row['status'] = 'SCHEDULED'
    # Only actual closed sales weeks are imported as settlement statements.
    # Open-week POS is still visible; source rules schedule its eventual receipt.
    data['raw/settlements.json']['rows'] = [
        row for row in data['raw/settlements.json']['rows']
        if date.fromisoformat(row['salesPeriodEnd']).weekday() == 6
    ]
    files = {name: encoded(value) for name, value in data.items() if not name.startswith('golden/')}
    version = '2.2.' + as_of.strftime('%Y%m%d')
    manifest = dict(seedVersion=version, inputSchemaVersion=2,
        generatorRuleVersion=p['ruleVersion'], generatedBy='infra/seed/tools/generate_cafe_auto_baseline.py',
        period={'start': '2024-09-01', 'end': str(cutoff)}, timeZone='Asia/Seoul',
        baseMonth=as_of.strftime('%Y-%m'), planningBaseDate=str(as_of), planningMonthlyEnd=str(horizon_end),
        storeCode=p['storeCode'], disclaimer=p['disclaimer'],
        requiredInputs=list(files),
        files=[dict(path=name, scope='INPUT', sha256=hashlib.sha256(content).hexdigest(), bytes=len(content))
               for name, content in sorted(files.items())])
    files['manifest.json'] = encoded(manifest)
    return files


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--as-of', required=True, type=date.fromisoformat)
    parser.add_argument('--output', required=True, type=Path)
    parser.add_argument('--verify', action='store_true')
    parser.add_argument('--profile', choices=sorted(PROFILES), default='cafe')
    parser.add_argument('--export-pos', type=Path, help='Write a new POS_STANDARD CSV; never overwrite an existing file')
    args = parser.parse_args()
    files = build(args.as_of, args.profile)
    if args.export_pos:
        if args.export_pos.exists():
            raise SystemExit('POS export target exists; choose a new file')
        args.export_pos.parent.mkdir(parents=True, exist_ok=True)
        args.export_pos.write_text(pos_csv(files), encoding='utf-8', newline='')
    existing = {p.relative_to(args.output).as_posix() for p in args.output.rglob('*') if p.is_file()}
    if args.verify:
        if existing != set(files) or any((args.output / name).read_bytes() != content for name, content in files.items()):
            raise SystemExit('Date-scoped fixture verification failed')
    else:
        if existing:
            raise SystemExit('Output must be empty; preserve existing fixture versions')
        for name, content in files.items():
            target = args.output / name
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_bytes(content)
    print(f"{PROFILES[args.profile]['label']} observations through {args.as_of - timedelta(days=1)}: {len(files)} files")


if __name__ == '__main__':
    main()
