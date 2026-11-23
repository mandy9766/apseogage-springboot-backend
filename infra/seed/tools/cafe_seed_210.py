"""Deterministic synthetic cafe source ledger. All money is integer KRW."""
from collections import defaultdict
from datetime import date, timedelta
from calendar import monthrange

START, END = date(2024, 9, 1), date(2026, 8, 31)
MAIN, RESERVE = 'cafe-operating', 'cafe-reserve'
CLOSED = {date(2025, 2, d) for d in (4, 5, 6, 7)} | {date(2026, 2, 17), date(2026, 2, 18)}
WEEKDAY = (0, 85, 94, 100, 112, 138, 128)
SEASON = (90, 91, 99, 103, 109, 116, 123, 120, 108, 101, 97, 96)
METHODS = ('CARD', 'EASY_PAY', 'DELIVERY_APP', 'CASH')
MENU = (('아메리카노', 4800), ('라떼', 5700), ('바닐라라떼', 6400),
        ('과일에이드', 6500), ('크로플', 7800), ('샌드위치', 8900))


def days(start=START, end=END):
    while start <= end:
        yield start
        start += timedelta(days=1)


def next_banking_day(day):
    while day.weekday() >= 5:
        day += timedelta(days=1)
    return day


def business_days_after(day, count):
    for _ in range(count):
        day = next_banking_day(day + timedelta(days=1))
    return day


def ceil_multiple(value, pack):
    return ((value + pack - 1) // pack) * pack


def build_ledger(observation_end=END, settlement_delay_business_days=3):
    if not END <= observation_end <= date(2026, 10, 31):
        raise ValueError('Supported observation cutoffs: 2026-08-31..2026-10-31')
    cutoff = observation_end
    pos, bank, purchases, bills, settlements = [], [], [], [], []
    monthly_orders = defaultdict(int)
    monthly_sales = defaultdict(int)
    accounts = {'storeCode': 'CAFE-SEED-021', 'cashAccounts': [
        {'externalAccountId': MAIN, 'accountNumber': '9990210000001', 'bankCode': '999',
         'bankName': '합성 시연은행', 'accountType': 'CHECKING', 'label': '카페 운영',
         'openingBalance': 16000000, 'openedAt': '2024-08-01', 'currency': 'KRW'},
        {'externalAccountId': RESERVE, 'accountNumber': '9990210000002', 'bankCode': '999',
         'bankName': '합성 시연은행', 'accountType': 'SAVINGS', 'label': '예비 자금',
         'openingBalance': 6000000, 'openedAt': '2024-08-01', 'currency': 'KRW'}],
        'loanAccounts': [], 'note': '합성 카페 시연 계좌; 실계좌가 아닙니다.'}
    cards = [
        {'cardRef': 'materials', 'issuerCode': '999', 'issuerName': '합성 재료카드',
         'name': '가온카페 재료·포장재', 'numberMasked': '****-****-****-2101',
         'productId': 'cafe-materials-210', 'withdrawalAccountRef': MAIN, 'withdrawalWeekday': 4},
        {'cardRef': 'operations', 'issuerCode': '998', 'issuerName': '합성 운영카드',
         'name': '가온카페 운영·장비', 'numberMasked': '****-****-****-2102',
         'productId': 'cafe-operations-210', 'withdrawalAccountRef': MAIN, 'withdrawalWeekday': 1}]

    def bank_row(rid, day, amount, direction, description, category, party=None, account=MAIN):
        if START <= day <= cutoff and amount > 0:
            bank.append(dict(sourceRecordId=rid, externalAccountId=account, occurredDate=str(day),
                             direction=direction, amount=amount, description=description,
                             category=category, counterpartyName=party))

    def purchase(rid, day, amount, merchant, category, card='materials', cancelled=False,
                 quantity=None, unit_price=None):
        if not START <= day <= cutoff:
            return
        purchases.append(dict(sourceRecordId=rid, providerTransactionId=rid, cardRef=card,
            categoryId=category, categoryName=category, merchantId='synthetic-'+category,
            merchantName=merchant, date=str(day), time='10:30:00', amount=amount,
            status='CANCELLED' if cancelled else 'APPROVED', billed=False,
            paymentStatus='CANCELLED' if cancelled else 'UNPAID', billRef=None,
            quantity=quantity, unitPrice=unit_price))

    # A deterministic order basket is priced first; channel rows only partition those orders.
    # Restock quantities are planned for a complete month. Future sales used to
    # construct the synthetic business are never exported as observations.
    demand_end = cutoff.replace(day=monthrange(cutoff.year, cutoff.month)[1])
    for day in days(end=demand_end):
        open_day = day.weekday() != 0 and day not in CLOSED
        trend = 106 if day >= date(2025, 9, 1) else 100
        noise = 94 + (day.toordinal() * 7 % 13)
        promo = 105 if date(2025, 11, 4) <= day <= date(2025, 12, 1) else 100
        target = (85 * WEEKDAY[day.weekday()] * SEASON[day.month-1] * trend * noise * promo + 100**5//2) // 100**5 if open_day else 0
        sums = {method: dict(gross=0, cancel=0, refund=0, count=0) for method in METHODS}
        for index in range(target):
            method = METHODS[(index * 7 + day.toordinal()) % len(METHODS)]
            menu_index = (index * 11 + day.toordinal() // 3) % len(MENU)
            item, price = MENU[menu_index]
            if day.month in (6, 7, 8) and item == '아메리카노' and index % 3 == 0:
                price = 6500  # summer iced fruit drink in this basket slot
            if (index + day.day) % 9 == 0:
                price += 2600  # a pastry added to the ticket
            row = sums[method]
            row['gross'] += price
            row['count'] += 1
            if method == 'CARD' and index == 8 and day.day in (8, 19):
                row['cancel'] += price
            if method == 'DELIVERY_APP' and index == 10 and day.day in (12, 26):
                row['refund'] += price
        month = str(day)[:7]
        monthly_orders[month] += target
        if day > cutoff:
            continue
        for method in METHODS:
            s = sums[method]
            net = s['gross'] - s['cancel'] - s['refund']
            pos.append(dict(sourceRecordId=f'pos-{day}-{method}', salesDate=str(day), paymentMethod=method,
                grossSalesAmount=s['gross'], cancelAmount=s['cancel'], refundAmount=s['refund'],
                netSalesAmount=net, orderCount=s['count'], businessDay=open_day))
            monthly_sales[month] += net
            if method == 'CASH':
                bank_row(f'tx-cash-{day}', day, net, 'IN', '현금 매출 입금', '현금입금')

    groups = defaultdict(int)
    for row in pos:
        if row['paymentMethod'] == 'CASH' or not row['netSalesAmount']:
            continue
        day = date.fromisoformat(row['salesDate'])
        week_start = max(START, day - timedelta(days=day.weekday()))
        channel = 'DELIVERY' if row['paymentMethod'] == 'DELIVERY_APP' else 'CARD'
        groups[(week_start, channel)] += row['netSalesAmount']
    for (start, channel), gross in sorted(groups.items()):
        period_end = min(cutoff, start + timedelta(days=6-start.weekday()))
        expected = business_days_after(period_end, 5 if channel == 'DELIVERY' else 3)
        delayed = channel == 'CARD' and start == date(2026, 8, 17)
        actual = business_days_after(expected, settlement_delay_business_days) if delayed else expected
        fee = (gross * (180 if channel == 'DELIVERY' else 22) + 5000) // 10000
        rid = f'stl-{channel.lower()}-{start}'
        settlements.append(dict(sourceRecordId=rid, paymentChannel=channel,
            salesPeriodStart=str(start), salesPeriodEnd=str(period_end), grossAmount=gross,
            deductionAmount=fee, expectedNetAmount=gross-fee, expectedSettlementDate=str(expected),
            deductionBreakdown={'정산공제': fee}, delayed=delayed,
            delayDays=(actual-expected).days, actualSettlementDate=str(actual) if actual <= cutoff else None))
        bank_row('tx-'+rid, actual, gross-fee, 'IN', channel+' 정산 입금', '정산입금', '합성 '+channel+' 정산사')

    # Supplies are bought in packs on four fixed restock dates, with a buffer.
    opening_loan = 36000000
    outstanding = opening_loan
    loan_schedule = []
    tax_notices = []
    for month, orders in sorted(monthly_orders.items()):
        first = date.fromisoformat(month+'-01')
        bank_row('tx-rent-'+month, first.replace(day=25), 2500000, 'OUT', '카페 월세', '임차료', '합성 임대인')
        for employee, amount in (('매니저', 2700000), ('파트타임', 1700000)):
            bank_row(f'tx-payroll-{employee}-{month}', first.replace(day=10), amount,
                     'OUT', employee+' 급여', '인건비', '합성 '+employee)
        utility = 430000 + (190000 if first.month in (12, 1, 2) else 75000 if first.month in (7, 8) else 0)
        bank_row('tx-utility-'+month, first.replace(day=16), utility,
                 'OUT', '전기·수도 요금', '공과금', '합성 공과금')
        bank_row('tx-owner-'+month, first.replace(day=28), 3100000,
                 'OUT', '사업주 생활비 인출', '사업주인출', '합성 사업주')
        interest = (outstanding * 48 + 6000) // 12000
        principal = min(outstanding, 650000-interest)
        if first.replace(day=20) <= cutoff:
            outstanding -= principal
            loan_schedule.append(dict(month=month, principal=principal, interest=interest, outstanding=outstanding))
        bank_row('tx-loan-principal-'+month, first.replace(day=20), principal,
                 'OUT', '대출 원금 상환', '대출원금', '합성 시연은행')
        bank_row('tx-loan-interest-'+month, first.replace(day=20), interest,
                 'OUT', '대출 이자 납부', '대출이자', '합성 시연은행')
        bean_price = 26000 if first >= date(2026, 3, 1) else 24000
        supplies = (
            ('원두', ceil_multiple((orders * 19 + 999)//1000 + 5, 5), bean_price, 5),
            ('우유', ceil_multiple((orders * 58 + 99)//100 + 48, 24), 1900, 24),
            ('시럽', ceil_multiple((orders * 2 + 99)//100 + 4, 6), 9500, 6),
            ('포장재', ceil_multiple((orders * 38 + 99)//100 + 100, 100), 320, 100))
        for item, qty, unit, pack in supplies:
            packs = qty // pack
            for n, dom in enumerate((3, 10, 17, 24)):
                batch = (packs//4 + (1 if n < packs%4 else 0)) * pack
                if batch:
                    day = first.replace(day=dom)
                    purchase(f'hc-{item}-{day}', day, batch*unit,
                             '합성 '+item+' 도매', item, quantity=batch, unit_price=unit)
        for name, dom, amount in (('POS 구독', 5, 65000), ('통신', 12, 85000), ('청소용품', 22, 120000)):
            purchase(f'hc-{name}-{month}', first.replace(day=dom), amount,
                     '합성 '+name, name, 'operations')
        if first.month in (1, 4, 7, 10):
            due = first.replace(day=15)
            amount = 580000 if first.month in (1, 7) else 430000
            tax_notices.append(dict(noticeId=f'tax-{month}', dueDate=str(due), amount=amount,
                title='합성 정기 세금 고지', classification='SYNTHETIC_NOTICE', status='PAID' if due <= cutoff else 'SCHEDULED'))
            bank_row('tx-tax-'+month, due, amount, 'OUT', '합성 고지 세금 납부', '세금납부', '합성 세금 납부처')

    bank_row('tx-aircon-2025-07-17', date(2025, 7, 17), 850000,
             'OUT', '냉방기 일회성 수리', '수선비', '합성 냉방수리')
    bank_row('tx-insurance-2026-10-15', date(2026, 10, 15), 480000,
             'OUT', '카페 화재보험 갱신', '보험료', '합성 보험사')
    purchase('hc-ad-2025-11-04', date(2025, 11, 4), 350000, '합성 지역광고', '광고비', 'operations')
    purchase('hc-grinder-2026-06-09', date(2026, 6, 9), 1200000, '합성 커피기기', '장비', 'operations')
    purchase('hc-check-approved', date(2025, 4, 8), 12000, '합성 소모품상점', '소모품', 'operations')
    purchase('hc-check-cancelled', date(2025, 4, 8), 18000, '합성 소모품상점', '소모품', 'operations', True)
    purchase('hc-pending-boundary', END, 7000, '합성 온라인상점', '소모품', 'operations')
    for direction, account in (('OUT', MAIN), ('IN', RESERVE)):
        bank_row('tx-transfer-'+direction, date(2025, 6, 30), 1000000, direction,
                 '예비계좌 내부이체', '계좌이체', '합성 사업주', account)

    # A bill closes on the 25th; approved purchases after that stay unbilled at the observation cutoff.
    bill_groups = defaultdict(list)
    for tx in purchases:
        if tx['status'] == 'CANCELLED':
            continue
        day = date.fromisoformat(tx['date'])
        close_month = day.month + (day.day > 25)
        close_year = day.year + (close_month > 12)
        close_month = (close_month-1) % 12 + 1
        close = date(close_year, close_month, 25)
        if close <= cutoff:
            bill_groups[(tx['cardRef'], close)].append(tx)
    for (card, close), rows in sorted(bill_groups.items()):
        next_month = close.month % 12 + 1
        next_year = close.year + (close.month == 12)
        due_day = 12 if card == 'materials' else 15
        due = next_banking_day(date(next_year, next_month, due_day))
        rid = f'hcb-{card}-{close}'
        paid = due <= cutoff
        amount = sum(t['amount'] for t in rows)
        for tx in rows:
            tx.update(billed=True, billRef=rid, paymentStatus='PAID' if paid else 'UNPAID')
        bills.append(dict(sourceRecordId=rid, cardRef=card, month=str(close)[:7], week=(close.day-1)//7+1,
            billingDate=str(close), totalAmount=amount, status='PAID' if paid else 'UNPAID',
            paymentDate=str(due) if paid else None, paymentTime='09:00:00' if paid else None,
            bankPaymentRef='tx-'+rid if paid else None, scheduledPaymentDate=str(due)))
        bank_row('tx-'+rid, due, amount, 'OUT', '사업용 카드대금 '+card,
                 '카드대금', '합성 '+card+' 카드')

    bank.sort(key=lambda tx: (tx['occurredDate'], tx['sourceRecordId']))
    balances = {a['externalAccountId']: a['openingBalance'] for a in accounts['cashAccounts']}
    for row in bank:
        balances[row['externalAccountId']] += row['amount'] * (1 if row['direction'] == 'IN' else -1)
        row['balanceAfter'] = balances[row['externalAccountId']]
    next_loan = cutoff.replace(day=20)
    if next_loan <= cutoff:
        next_loan = (cutoff.replace(day=1) + timedelta(days=32)).replace(day=20)
    accounts['loanAccounts'] = [dict(externalLoanId='cafe-loan', productName='합성 카페 운전자금',
        openingOutstanding=outstanding, interestRate='4.800000', maturityAt='2029-08-31',
        repaymentDay=20, repaymentAmount=650000, repaymentType='원리금균등',
        nextRepaymentAt=str(next_loan))]

    summary = []
    for month, sales in sorted(monthly_sales.items()):
        month_bank = [t for t in bank if t['occurredDate'].startswith(month)]
        month_card = [t for t in purchases if t['date'].startswith(month)]
        summary.append(dict(month=month, netSales=sales,
            cashIn=sum(t['amount'] for t in month_bank if t['direction'] == 'IN'),
            cashOut=sum(t['amount'] for t in month_bank if t['direction'] == 'OUT'),
            cardApproved=sum(t['amount'] for t in month_card if t['status'] == 'APPROVED'),
            cardCount=len(month_card),
            operatingClosing=next(t['balanceAfter'] for t in reversed(month_bank) if t['externalAccountId'] == MAIN)))

    future_loan = []
    future_balance = outstanding
    for n in range(1, 13):
        total_month = next_loan.year*12 + next_loan.month - 1 + n - 1
        year, month_index = divmod(total_month, 12)
        month = month_index + 1
        interest = (future_balance * 48 + 6000) // 12000
        principal = min(future_balance, 650000-interest)
        future_balance -= principal
        future_loan.append(dict(dueDate=str(date(year, month, 20)), principal=principal,
                                interest=interest, remainingPrincipal=future_balance))
    for n in range(13):
        year, month_index = divmod(cutoff.year*12 + cutoff.month - 1 + n, 12)
        month = month_index + 1
        due = date(year, month, 15)
        if month not in (1, 4, 7, 10) or due <= cutoff or any(t['dueDate'] == str(due) for t in tax_notices):
            continue
        amount = 580000 if month in (1, 7) else 430000
        tax_notices.append(dict(noticeId='tax-'+str(due)[:7], dueDate=str(due), amount=amount,
            title='합성 정기 세금 고지', classification='SYNTHETIC_NOTICE', status='SCHEDULED'))
    evidence = dict(storeCode='CAFE-SEED-021', sourceType='SYNTHETIC_DOCUMENTED_TEST_FIXTURE',
        basis='SOURCE_DOCUMENTED', provenance='TEST_FIXTURE',
        observationPeriod={'start':str(START),'end':str(cutoff)}, observationCutoff=str(cutoff),
        accountScope={'includedAccountRefs':[MAIN, RESERVE], 'heldCardRefs':['materials','operations'],
            'cashSalesDepositRule':'same-day operating-account deposit',
            'exclusions':['personal accounts', 'cash held outside stated deposits']},
        taxNotices=tax_notices,
        cardBillingRules=[dict(cardRef=card, closeDay=25, paymentDayNextMonth=12 if card=='materials' else 15,
            weekendAdjustment='next banking day', withdrawalAccountRef=MAIN) for card in ('materials','operations')],
        settlementRules=[dict(channel=channel, group='Monday-Sunday sales',
            lagBusinessDays=5 if channel=='DELIVERY' else 3,
            deductionBasisPoints=180 if channel=='DELIVERY' else 22) for channel in ('CARD','DELIVERY')],
        futureLoanSchedule={'asOfDate':str(cutoff),'contractualOpeningPrincipal':outstanding,
                            'installments':future_loan},
        expenseRecognitionNote='재료 구매는 포장 단위 보충의 현금·카드 지출이며 일별 소비원가와 다를 수 있습니다.',
        taxNote='합성 납부 고지 일정; 실제 세법 계산이나 세무 자문이 아닙니다.')

    return {'raw/accounts.json':accounts, 'raw/bank-transactions.json':{'transactions':bank},
        'raw/pos-sales.json':{'rows':pos}, 'raw/settlements.json':{'rows':settlements},
        'raw/planned-expenses.json':{'rows':[] if cutoff >= date(2026, 10, 15) else [dict(sourceRecordId='plan-insurance', dueDate='2026-10-15',
            amount=480000, title='카페 화재보험 갱신', category='보험료', status='PLANNED')]},
        'raw/held-cards.json':{'periodStart':str(START), 'periodEnd':str(cutoff), 'cards':cards},
        'raw/held-card-transactions.json':{'transactions':sorted(purchases, key=lambda t:(t['date'],t['sourceRecordId']))},
        'raw/held-card-bills.json':{'bills':bills}, 'raw/business-evidence.json':evidence,
        'calendar.json':dict(timeZone='Asia/Seoul', weeklyClosedDay='MONDAY',
            closedDates=[dict(date=str(d), reason='합성 시연 휴무') for d in sorted(CLOSED)],
            note='실제 공휴일 정본이 아닌 합성 달력'),
        'golden/monthly-ledger.json':{'months':summary},
        'golden/loan-schedule.json':{'openingOutstanding':opening_loan,'months':loan_schedule},
        'golden/card-reconciliation.json':{'bills':[dict(billRef=b['sourceRecordId'],
            transactionRefs=[t['sourceRecordId'] for t in purchases if t['billRef']==b['sourceRecordId']],
            amount=b['totalAmount'],bankPaymentRef=b['bankPaymentRef']) for b in bills]}}
