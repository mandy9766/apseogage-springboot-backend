"""Explicit dated follow-up fixture. No DB/API writes; never overwrite a dataset."""
import argparse
import hashlib
import json
from datetime import date, timedelta
from pathlib import Path
from generate_seed_200 import build as historical, encoded, pos_csv
from cafe_seed_200 import END, MAIN, METHODS, WEEKDAY, half_up_ratio


def build(as_of):
    # Historical cards/debt stay observed at August close, not fabricated as current.
    if not date(2026, 9, 22) <= as_of <= date(2026, 11, 1):
        raise ValueError('Supported demo dates: 2026-09-22..2026-11-01; regenerate a reviewed scenario outside this window')
    end = as_of - timedelta(days=1)
    data = {n: json.loads(b) for n, b in historical().items()
            if n.endswith('.json') and not n.startswith('golden/') and n != 'manifest.json'}
    pos = data['raw/pos-sales.json']['rows']
    data['raw/held-cards.json'].update(periodStart='2024-09-01', periodEnd='2026-08-31')
    for loan in data['raw/accounts.json']['loanAccounts']:
        loan['nextRepaymentAt'] = str(date(2026, 9, min(loan['repaymentDay'], 30)))
    bank = data['raw/bank-transactions.json']['transactions']

    def expense(rid, day, amount, description):
        bank.append(dict(sourceRecordId=rid, externalAccountId=MAIN, occurredDate=str(day),
                         direction='OUT', amount=amount, description=description,
                         category='소모품', counterpartyName='합성 카페 소모품상사'))

    day = END + timedelta(days=1)
    while day <= end:
        for method, base in METHODS.items():
            gross = half_up_ratio(base * WEEKDAY[day.weekday()], 100)
            # Only an observed OPEN day can be a sales-drop scenario.
            if day == end and day.weekday() != 0:
                gross = half_up_ratio(gross, 2)
            pos.append(dict(sourceRecordId=f'pos-{day}-{method}', salesDate=str(day), paymentMethod=method,
                            grossSalesAmount=gross, cancelAmount=0, refundAmount=0, netSalesAmount=gross,
                            orderCount=gross//8500, businessDay=day.weekday()!=0))
            # Recent POS is import evidence only. Do not invent bank receipts or matching settlements.
        day += timedelta(days=1)
    for i in range(1, 11):
        expense(f'demo-small-{i:02}', end-timedelta(days=i*2), 30000, '시연 소모품 정기 구매')
    expense('demo-large-expense', end, 330000, '시연 소모품 긴급 대량 구매')
    bank.sort(key=lambda r: (r['occurredDate'], r['sourceRecordId']))
    balances = {a['externalAccountId']: a['openingBalance'] for a in data['raw/accounts.json']['cashAccounts']}
    for row in bank:
        key = row['externalAccountId']
        balances[key] += row['amount'] * (1 if row['direction']=='IN' else -1)
        row['balanceAfter'] = balances[key]
    types = ['LARGE_EXPENSE']
    if end.weekday() != 0:
        types.append('SALES_DROP')
    data['demo/scenario.json'] = dict(asOf=str(as_of), observationEnd=str(end), expectedAlertTypes=types,
        largeExpense=dict(sourceRecordId='demo-large-expense', amount=330000, previousMedian=30000,
                          sampleSourceRecordIds=[f'demo-small-{i:02}' for i in range(1, 11)], category='VARIABLE_OPEX'),
        deferred=['RECURRING_COST_CHANGED: REC-02 rejects re-editing a processed candidate (409); no artificial status resets'],
        limitations=['최근 POS는 매출 근거이며 입금·정산 완료를 뜻하지 않음',
                     '카드·대출 이력은 2026-08-31 기준; 미관측 최근 자료를 생성하지 않음',
                     '시연 소모품 거래 분류는 공개 API로 사용자 확인 필요'])
    files = {n: encoded(v) for n, v in data.items()}
    version = '2.1.' + as_of.strftime('%Y%m%d')
    manifest = dict(seedVersion=version, inputSchemaVersion=2, generatorRuleVersion='cafe-anomaly-1',
                    generatedBy='infra/seed/tools/generate_cafe_anomaly.py',
                    period=dict(start='2024-09-01', end=str(end)), timeZone='Asia/Seoul',
                    baseMonth=as_of.strftime('%Y-%m'), storeCode='CAFE-SEED-02',
                    disclaimer='합성 이상변화 시연. 별도 사업장에 적재; 실행일과 asOf 일치 필요.',
                    requiredInputs=[n for n in files if n.startswith('raw/') or n=='calendar.json'],
                    files=[dict(path=n, scope='INPUT' if n.startswith('raw/') or n=='calendar.json' else 'SCENARIO',
                                sha256=hashlib.sha256(b).hexdigest(), bytes=len(b)) for n,b in sorted(files.items())])
    files['manifest.json'] = encoded(manifest)
    return files


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--as-of', required=True, type=date.fromisoformat)
    parser.add_argument('--output', required=True, type=Path)
    args = parser.parse_args()
    files = build(args.as_of)
    # Atomic directory reservation: an old version (including its hash) is never rewritten.
    args.output.mkdir(parents=True, exist_ok=False)
    for name, content in files.items():
        target = args.output/name
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_bytes(content)
    (args.output/'pos-import.csv').write_text(pos_csv(files), encoding='utf-8-sig', newline='')
    print('Generated ' + json.loads(files['manifest.json'])['seedVersion'] + ' at ' + str(args.output))


if __name__ == '__main__':
    main()
