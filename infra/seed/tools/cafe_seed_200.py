"""Synthetic cafe ledger, fixed dates, integer amounts, no external writes."""
from collections import defaultdict
from datetime import date, timedelta

START, END = date(2024, 9, 1), date(2026, 8, 31)
MAIN, RESERVE = 'cafe-operating', 'cafe-reserve'
CLOSED = {date(2025, 2, d) for d in (4, 5, 6, 7)} | {date(2026, 2, 17), date(2026, 2, 18)}
SEASON = (90, 88, 97, 100, 105, 110, 115, 112, 103, 100, 96, 103)
WEEKDAY = (0, 90, 94, 100, 112, 132, 125)
METHODS = {'CARD': 450000, 'CASH': 85000, 'EASY_PAY': 145000, 'DELIVERY_APP': 140000}


def half_up_ratio(numerator, denominator):
    return (2 * numerator + denominator) // (2 * denominator)


def days(start=START, end=END):
    while start <= end:
        yield start
        start += timedelta(days=1)


def banking_day(day):
    while day.weekday() >= 5:
        day += timedelta(days=1)
    return day


def business_days_after(day, count):
    for _ in range(count):
        day = banking_day(day + timedelta(days=1))
    return day


def build_ledger():
    pos, bank, txs, bills, settlements = [], [], [], [], []
    monthly = defaultdict(int)
    accounts = {'storeCode': 'CAFE-SEED-02', 'cashAccounts': [
        {'externalAccountId': MAIN, 'accountNumber': '9990200000001', 'bankCode': '999',
         'bankName': '합성 시연은행', 'accountType': 'CHECKING', 'label': '카페 운영',
         'openingBalance': 18000000, 'openedAt': '2024-08-01', 'currency': 'KRW'},
        {'externalAccountId': RESERVE, 'accountNumber': '9990200000002', 'bankCode': '999',
         'bankName': '합성 시연은행', 'accountType': 'SAVINGS', 'label': '예비 자금',
         'openingBalance': 4000000, 'openedAt': '2024-08-01', 'currency': 'KRW'}],
        'loanAccounts': [], 'note': '합성 카페 시연 데이터. 실계좌가 아닙니다.'}
    cards = [{'cardRef': 'materials', 'issuerCode': '999', 'issuerName': '합성 재료카드',
              'name': '앞서카페 재료·포장재', 'numberMasked': '****-****-****-2001',
              'productId': 'cafe-materials', 'withdrawalAccountRef': MAIN, 'withdrawalWeekday': 3},
             {'cardRef': 'operations', 'issuerCode': '998', 'issuerName': '합성 운영카드',
              'name': '앞서카페 운영·장비', 'numberMasked': '****-****-****-2002',
              'productId': 'cafe-operations', 'withdrawalAccountRef': MAIN, 'withdrawalWeekday': 5}]

    def bank_row(rid, day, amount, direction, description, category, party=None, account=MAIN):
        if START <= day <= END and amount > 0:
            bank.append(dict(sourceRecordId=rid, externalAccountId=account, occurredDate=day.isoformat(),
                             direction=direction, amount=amount, description=description,
                             category=category, counterpartyName=party))

    def purchase(rid, day, amount, merchant, category, card='materials', cancelled=False, quantity=None, unit_price=None):
        txs.append(dict(sourceRecordId=rid, providerTransactionId=rid, cardRef=card,
                        categoryId=category, categoryName=category, merchantId='merchant-'+category,
                        merchantName=merchant, date=day.isoformat(), time='10:30:00', amount=amount,
                        status='CANCELLED' if cancelled else 'APPROVED', billed=False,
                        paymentStatus='CANCELLED' if cancelled else 'UNPAID', billRef=None,
                        quantity=quantity, unitPrice=unit_price))

    # Full calendar includes zero-sales closed days; these are not collection gaps.
    for day in days():
        for method, base in METHODS.items():
            trend = 104 if day >= date(2025, 9, 1) else 100
            ripple = 96 + (day.toordinal() * 17 % 9)
            promo = 103 if date(2025, 11, 4) <= day <= date(2025, 12, 1) else 100
            gross = 0 if day.weekday() == 0 or day in CLOSED else half_up_ratio(
                base * WEEKDAY[day.weekday()] * SEASON[day.month-1] * trend * ripple * promo, 100**5)
            gross = half_up_ratio(gross, 100) * 100
            cancel = half_up_ratio(gross * 2, 100) if method == 'CARD' and day.day in (8, 19) else 0
            refund = half_up_ratio(gross * 3, 100) if method == 'DELIVERY_APP' and day.day in (12, 26) else 0
            net = gross-cancel-refund
            pos.append(dict(sourceRecordId=f'pos-{day}-{method}', salesDate=str(day), paymentMethod=method,
                            grossSalesAmount=gross, cancelAmount=cancel, refundAmount=refund,
                            netSalesAmount=net, orderCount=gross//8500, businessDay=day.weekday()!=0 and day not in CLOSED))
            monthly[str(day)[:7]] += net
            if method == 'CASH':
                bank_row(f'tx-cash-{day}', day, net, 'IN', '현금 매출 입금', '현금입금')

    # Weekly settlement groups are clamped at history edges; pending money is not observed.
    groups = defaultdict(int)
    for r in pos:
        if r['paymentMethod'] == 'CASH' or r['netSalesAmount'] == 0:
            continue
        day = date.fromisoformat(r['salesDate'])
        start = max(START, day-timedelta(days=day.weekday()))
        groups[(start, 'DELIVERY' if r['paymentMethod']=='DELIVERY_APP' else 'CARD')] += r['netSalesAmount']
    for (start, channel), gross in sorted(groups.items()):
        end = min(END, start+timedelta(days=6-start.weekday()))
        expected = business_days_after(end, 3 if channel=='CARD' else 5)
        delayed = channel=='CARD' and start==date(2026, 8, 17)
        actual = business_days_after(expected, 3) if delayed else expected
        fee = half_up_ratio(gross*(210 if channel=='CARD' else 1880), 10000)
        rid = f'stl-{channel.lower()}-{start}'
        settlements.append(dict(sourceRecordId=rid, paymentChannel=channel, salesPeriodStart=str(start),
            salesPeriodEnd=str(end), grossAmount=gross, deductionAmount=fee, expectedNetAmount=gross-fee,
            expectedSettlementDate=str(expected), deductionBreakdown={'정산공제': fee}, delayed=delayed,
            delayDays=(actual-expected).days, actualSettlementDate=str(actual) if actual<=END else None))
        bank_row('tx-'+rid, actual, gross-fee, 'IN', channel+' 정산 입금', '정산입금', '합성 '+channel+' 정산사')

    outstanding = 48000000
    loan_schedule = []
    for month, revenue in sorted(monthly.items()):
        first = date.fromisoformat(month+'-01')
        bank_row('tx-rent-'+month, first.replace(day=25), 2400000, 'OUT', '카페 월세', '임차료', '합성 임대인')
        for employee, amount in [('매니저', 2700000), ('파트타임', 1500000)]:
            bank_row('tx-payroll-'+employee+'-'+month, first.replace(day=10), amount, 'OUT', employee+' 급여', '인건비', '합성 '+employee)
        utility = 420000 + (180000 if first.month in (7, 8, 12, 1) else 0)
        bank_row('tx-utility-'+month, first.replace(day=16), utility, 'OUT', '전기·수도 요금', '공과금', '합성 공과금')
        bank_row('tx-owner-'+month, first.replace(day=28), 8000000 if first>=date(2025,9,1) else 5500000,
                 'OUT', '사업주 인출', '사업주인출', '사업주 본인')
        interest = half_up_ratio(outstanding*485, 120000)
        principal = min(outstanding, 950000-interest)
        outstanding -= principal
        loan_schedule.append(dict(month=month, principal=principal, interest=interest, outstanding=outstanding))
        bank_row('tx-loan-principal-'+month, first.replace(day=20), principal, 'OUT', '대출 원금 상환', '대출원금', '합성 시연은행')
        bank_row('tx-loan-interest-'+month, first.replace(day=20), interest, 'OUT', '대출 이자 납부', '대출이자', '합성 시연은행')
        # Four purchase categories, weekly quantities derived from target consumption; integer unit prices.
        for item, weight, unit in [('원두', 12, 22000), ('우유', 9, 3000), ('시럽', 4, 12000), ('포장재', 5, 18000)]:
            price = half_up_ratio(unit*108, 100) if item=='원두' and first>=date(2026, 3, 1) else unit
            quantity = max(1, half_up_ratio(revenue*weight, 100*unit))
            for n, dom in enumerate((3, 10, 17, 24)):
                qty = quantity//4 + (1 if n < quantity%4 else 0)
                day = first.replace(day=dom)
                merchant = '합성 '+item+' 도매'
                if item=='원두' and first.month%3==0:
                    merchant = '  합성  원두 도매  '
                purchase(f'hc-{item}-{day}', day, qty*price, merchant, item, quantity=qty, unit_price=price)
        for name, dom, amount in [('POS 구독', 5, 55000), ('통신', 12, 77000), ('청소용품', 22, 110000)]:
            purchase(f'hc-{name}-{month}', first.replace(day=dom), amount, '합성 '+name, name, 'operations')

    bank_row('tx-aircon-2025-07-17', date(2025,7,17), 850000, 'OUT', '에어컨 일회성 수리', '수선비', '합성 냉방수리')
    purchase('hc-ad-2025-11-04', date(2025,11,4), 350000, '합성 지역광고', '광고비', 'operations')
    purchase('hc-grinder-2026-06-09', date(2026,6,9), 1200000, '합성 커피기기', '장비', 'operations')
    purchase('hc-check-approved', date(2025,4,8), 12000, '합성 소모품상점', '소모품', 'operations')
    purchase('hc-check-cancelled', date(2025,4,8), 18000, '합성 소모품상점', '소모품', 'operations', True)
    purchase('hc-pending-boundary', date(2026,8,31), 7000, '합성 온라인상점', '미확인', 'operations')
    # Transfer has equal and opposite bank entries and no new revenue.
    for direction, acc in [('OUT', MAIN), ('IN', RESERVE)]:
        bank_row('tx-transfer-'+direction, date(2025,6,30), 1000000, direction, '예비계좌 내부이체', '계좌이체', '사업주 본인', acc)

    bill_groups = defaultdict(list)
    for t in txs:
        day = date.fromisoformat(t['date'])
        if t['status']=='CANCELLED':
            continue
        week_end = day+timedelta(days=6-day.weekday())
        if week_end>END:
            continue
        # One bill per card + billing week. Billing date is the Sunday closing.
        bill_groups[(t['cardRef'], week_end)].append(t)
    for (card, close), rows in sorted(bill_groups.items()):
        weekday = 2 if card=='materials' else 4
        paid = close+timedelta(days=(weekday-close.weekday())%7 or 7)
        rid = f'hcb-{card}-{close}'
        bank_id = 'tx-'+rid if paid<=END else None
        amount = sum(t['amount'] for t in rows)
        for t in rows:
            t.update(billed=True, billRef=rid, paymentStatus='PAID' if paid<=END else 'UNPAID')
        bills.append(dict(sourceRecordId=rid, cardRef=card, month=str(close)[:7], week=(close.day-1)//7+1,
                          billingDate=str(close), totalAmount=amount, status='PAID' if paid<=END else 'UNPAID',
                          paymentDate=str(paid) if paid<=END else None, paymentTime='09:00:00' if paid<=END else None,
                          bankPaymentRef=bank_id, scheduledPaymentDate=str(paid)))
        bank_row('tx-'+rid, paid, amount, 'OUT', '사업용 카드대금 '+card, '카드대금', '합성 '+card+' 카드')
    bank.sort(key=lambda t: (t['occurredDate'], t['sourceRecordId']))
    balances = {a['externalAccountId']: a['openingBalance'] for a in accounts['cashAccounts']}
    for t in bank:
        balances[t['externalAccountId']] += t['amount']*(1 if t['direction']=='IN' else -1)
        t['balanceAfter'] = balances[t['externalAccountId']]
    # Existing loader's loan amount denotes current outstanding: publish the closing snapshot explicitly.
    accounts['loanAccounts'] = [dict(externalLoanId='cafe-loan', productName='합성 카페 운전자금',
        openingOutstanding=outstanding, interestRate='4.850000', maturityAt='2029-08-31',
        repaymentDay=20, repaymentAmount=950000, repaymentType='원리금균등')]
    summary = []
    for month, sales in sorted(monthly.items()):
        br = [t for t in bank if t['occurredDate'].startswith(month)]
        ct = [t for t in txs if t['date'].startswith(month)]
        summary.append(dict(month=month, netSales=sales, cashIn=sum(t['amount'] for t in br if t['direction']=='IN'),
                            cashOut=sum(t['amount'] for t in br if t['direction']=='OUT'),
                            cardApproved=sum(t['amount'] for t in ct if t['status']=='APPROVED'),
                            cardCount=len(ct), operatingClosing=next(t['balanceAfter'] for t in reversed(br) if t['externalAccountId']==MAIN)))
    return {'raw/accounts.json': accounts, 'raw/bank-transactions.json': {'transactions':bank},
            'raw/pos-sales.json': {'rows':pos}, 'raw/settlements.json': {'rows':settlements},
            'raw/planned-expenses.json': {'rows':[dict(sourceRecordId='plan-insurance', dueDate='2026-10-15',
                amount=480000, title='카페 화재보험 갱신', category='보험료', status='PLANNED')]},
            'raw/held-cards.json': {'cards':cards}, 'raw/held-card-transactions.json': {'transactions':sorted(txs,key=lambda t:(t['date'],t['sourceRecordId']))},
            'raw/held-card-bills.json': {'bills':bills},
            'calendar.json': dict(timeZone='Asia/Seoul', weeklyClosedDay='MONDAY',
                closedDates=[dict(date=str(d),reason='시연용 휴무') for d in sorted(CLOSED)], note='실제 공휴일 정본이 아닌 합성 달력'),
            'golden/monthly-ledger.json': {'months':summary},
            'golden/loan-schedule.json': {'openingOutstanding':48000000,'months':loan_schedule},
            'golden/card-reconciliation.json': {'bills': [dict(billRef=b['sourceRecordId'],
                transactionRefs=[t['sourceRecordId'] for t in txs if t['billRef']==b['sourceRecordId']],
                amount=b['totalAmount'],bankPaymentRef=b['bankPaymentRef']) for b in bills]}}
