"""Deterministic synthetic restaurant source ledger for the 싸피식당 demo. All money is integer KRW.

Same file/field/ID contract as ``cafe_seed_210.py``; only display names, amounts and ratios differ.
Logic-coupled vocabulary is kept on purpose:
- bank ``category`` uses the cafe's Korean words (BaselineEvidenceReader and the estimator read them);
- food purchases use the code ``MATERIAL_COST`` because the estimator's Korean map is cafe-only;
- descriptions carry exactly one GeneralClassificationPolicy keyword where a rule exists.
"""
from collections import defaultdict
from datetime import date, timedelta
from calendar import monthrange

START, END = date(2024, 9, 1), date(2026, 8, 31)
MAIN, RESERVE = 'restaurant-operating', 'restaurant-reserve'
STORE_CODE = 'SSAFY-RESTAURANT-01'
OPERATING_BANK, RESERVE_BANK = ('004', 'KB국민은행'), ('088', '신한은행')
CARD_ISSUERS = {'materials': ('366', '신한카드'), 'operations': ('381', 'KB국민카드')}
CLOSED = {date(2025, 1, d) for d in (28, 29, 30)} | {date(2025, 10, d) for d in (5, 6, 7)} \
    | {date(2026, 2, d) for d in (16, 17, 18)}
WEEKDAY = (0, 112, 108, 106, 114, 126, 92)   # Monday closed; office-area lunch peaks on weekdays
SEASON = (97, 94, 100, 101, 103, 99, 96, 95, 102, 104, 103, 109)
METHODS = ('CARD', 'EASY_PAY', 'DELIVERY_APP', 'CASH')
MENU = (('김치찌개', 9000), ('된장찌개', 9000), ('제육볶음', 10500),
        ('돈까스', 11000), ('비빔밥', 9500), ('불고기정식', 12500))
EMPLOYEES = (('주방장', '이정훈', 3200000), ('홀 매니저', '김하늘', 2400000), ('파트타임', '최민지', 1300000))
CARD_NAMES = {'materials': '신한 사업자카드', 'operations': 'KB국민 비즈니스카드'}
CARD_BILLS = {'materials': '신한카드 대금(식자재)', 'operations': 'KB국민카드 대금(소모품)'}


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
    accounts = {'storeCode': STORE_CODE, 'cashAccounts': [
        {'externalAccountId': MAIN, 'accountNumber': '46890104312401', 'bankCode': OPERATING_BANK[0],
         'bankName': OPERATING_BANK[1], 'accountType': 'CHECKING', 'label': '식당 운영',
         'openingBalance': 12000000, 'openedAt': '2024-08-01', 'currency': 'KRW'},
        {'externalAccountId': RESERVE, 'accountNumber': '110431312402', 'bankCode': RESERVE_BANK[0],
         'bankName': RESERVE_BANK[1], 'accountType': 'SAVINGS', 'label': '예비 자금',
         'openingBalance': 7000000, 'openedAt': '2024-08-01', 'currency': 'KRW'}],
        'loanAccounts': [], 'note': '가상 식당 계좌; 실계좌가 아닙니다.'}
    cards = [
        {'cardRef': 'materials', 'issuerCode': CARD_ISSUERS['materials'][0], 'issuerName': CARD_ISSUERS['materials'][1],
         'name': CARD_NAMES['materials'], 'numberMasked': '****-****-****-3101',
         'productId': 'restaurant-materials-01', 'withdrawalAccountRef': MAIN, 'withdrawalWeekday': 4},
        {'cardRef': 'operations', 'issuerCode': CARD_ISSUERS['operations'][0], 'issuerName': CARD_ISSUERS['operations'][1],
         'name': CARD_NAMES['operations'], 'numberMasked': '****-****-****-3102',
         'productId': 'restaurant-operations-01', 'withdrawalAccountRef': MAIN, 'withdrawalWeekday': 1}]

    def bank_row(rid, day, amount, direction, description, category, party=None, account=MAIN):
        if START <= day <= cutoff and amount > 0:
            bank.append(dict(sourceRecordId=rid, externalAccountId=account, occurredDate=str(day),
                             direction=direction, amount=amount, description=description,
                             category=category, counterpartyName=party))

    def purchase(rid, day, amount, merchant, category, card='materials', cancelled=False,
                 quantity=None, unit_price=None, merchant_id=None):
        if not START <= day <= cutoff:
            return
        purchases.append(dict(sourceRecordId=rid, providerTransactionId=rid, cardRef=card,
            categoryId=category, categoryName=category, merchantId=merchant_id or 'merchant-'+category,
            merchantName=merchant, date=str(day), time='10:30:00', amount=amount,
            status='CANCELLED' if cancelled else 'APPROVED', billed=False,
            paymentStatus='CANCELLED' if cancelled else 'UNPAID', billRef=None,
            quantity=quantity, unitPrice=unit_price))

    # Orders are priced first; channel rows only partition those orders.
    demand_end = cutoff.replace(day=monthrange(cutoff.year, cutoff.month)[1])
    for day in days(end=demand_end):
        open_day = day.weekday() != 0 and day not in CLOSED
        trend = 105 if day >= date(2025, 9, 1) else 100
        noise = 94 + (day.toordinal() * 7 % 13)
        promo = 106 if date(2025, 11, 4) <= day <= date(2025, 12, 1) else 100
        target = (76 * WEEKDAY[day.weekday()] * SEASON[day.month-1] * trend * noise * promo + 100**5//2) // 100**5 if open_day else 0
        # The observation cutoff is "yesterday" for the analysis: a rainy day sells ~60% of plan (SALES_DROP).
        # Restock follows the planned orders, so the rest of the month stays identical across analysis dates.
        sold = target * 60 // 100 if day == cutoff else target
        sums = {method: dict(gross=0, cancel=0, refund=0, count=0) for method in METHODS}
        for index in range(sold):
            method = METHODS[(index * 7 + day.toordinal()) % len(METHODS)]
            menu_index = (index * 11 + day.toordinal() // 3) % len(MENU)
            item, price = MENU[menu_index]
            if day.month in (6, 7, 8) and item == '된장찌개' and index % 3 == 0:
                price = 10000  # summer 냉면 in this basket slot
            if (index + day.day) % 7 == 0:
                price += 2000  # a side dish or drink added to the ticket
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
                bank_row(f'tx-cash-{day}', day, net, 'IN', '현금 매출 입금', '현금입금', '매장 현금 입금')

    groups = defaultdict(int)
    for row in pos:
        if row['paymentMethod'] == 'CASH' or not row['netSalesAmount']:
            continue
        day = date.fromisoformat(row['salesDate'])
        week_start = max(START, day - timedelta(days=day.weekday()))
        channel = 'DELIVERY' if row['paymentMethod'] == 'DELIVERY_APP' else 'CARD'
        groups[(week_start, channel)] += row['netSalesAmount']
    deposit = {'CARD': ('카드매출 입금', '카드 가맹점대금'), 'DELIVERY': ('배달앱 매출 입금', '우아한형제들(배달의민족)')}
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
        description, party = deposit[channel]
        bank_row('tx-'+rid, actual, gross-fee, 'IN', description, '정산입금', party)

    # Ingredients are bought in packs on four fixed restock dates, with a buffer.
    opening_loan = 36000000
    outstanding = opening_loan
    loan_schedule = []
    tax_notices = []
    for month, orders in sorted(monthly_orders.items()):
        first = date.fromisoformat(month+'-01')
        bank_row('tx-rent-'+month, first.replace(day=25), 3200000, 'OUT', '매장 월세', '임차료', '역삼빌딩 관리사무소')
        for n, (role, person, amount) in enumerate(EMPLOYEES):
            bank_row(f'tx-payroll-{n}-{month}', first.replace(day=10), amount,
                     'OUT', role+' 급여', '인건비', person)
        utility = 620000 + (220000 if first.month in (12, 1, 2) else 90000 if first.month in (7, 8) else 0)
        bank_row('tx-utility-'+month, first.replace(day=16), utility,
                 'OUT', '가스·수도 요금', '공과금', '서울도시가스')
        bank_row('tx-owner-'+month, first.replace(day=28), 3800000,
                 'OUT', '사업주출금', '사업주인출', '대표자 본인')
        interest = (outstanding * 48 + 6000) // 12000
        principal = min(outstanding, 650000-interest)
        if first.replace(day=20) <= cutoff:
            outstanding -= principal
            loan_schedule.append(dict(month=month, principal=principal, interest=interest, outstanding=outstanding))
        bank_row('tx-loan-principal-'+month, first.replace(day=20), principal,
                 'OUT', '대출 원금 상환', '대출원금', 'KB국민은행 대출')
        bank_row('tx-loan-interest-'+month, first.replace(day=20), interest,
                 'OUT', '대출 이자 납부', '대출이자', 'KB국민은행 대출')
        meat_price = 17500 if first >= date(2026, 3, 1) else 16000
        supplies = (
            ('meat', '강남축산', ceil_multiple((orders * 10 + 99)//100 + 5, 5), meat_price, 5),
            ('vegetable', '역삼청과', ceil_multiple((orders * 24 + 99)//100 + 20, 10), 3500, 10),
            ('grain', '테헤란 양곡상회', ceil_multiple((orders * 8 + 99)//100 + 10, 10), 6000, 10),
            ('container', '바른포장', ceil_multiple((orders * 22 + 99)//100 + 50, 50), 250, 50))
        for item, merchant, qty, unit, pack in supplies:
            packs = qty // pack
            for n, dom in enumerate((3, 10, 17, 24)):
                batch = (packs//4 + (1 if n < packs%4 else 0)) * pack
                if batch:
                    day = first.replace(day=dom)
                    purchase(f'hc-{item}-{day}', day, batch*unit, merchant, 'MATERIAL_COST',
                             quantity=batch, unit_price=unit, merchant_id='merchant-'+item)
        for name, merchant, dom, amount in (('POS 구독', '포스 이용료', 5, 65000), ('통신', 'KT 매장인터넷', 12, 88000),
                                            ('청소용품', '위생·청소용품', 22, 140000)):
            purchase(f'hc-{name}-{month}', first.replace(day=dom), amount, merchant, name, 'operations')
        if first.month in (1, 4, 7, 10):
            due = first.replace(day=15)
            amount = 720000 if first.month in (1, 7) else 540000
            tax_notices.append(dict(noticeId=f'tax-{month}', dueDate=str(due), amount=amount,
                title='부가가치세 예정고지', classification='SYNTHETIC_NOTICE', status='PAID' if due <= cutoff else 'SCHEDULED'))
            bank_row('tx-tax-'+month, due, amount, 'OUT', '부가세 예정고지 납부', '세금납부', '역삼세무서')

    bank_row('tx-aircon-2025-07-17', date(2025, 7, 17), 950000,
             'OUT', '주방 환기설비 수리', '수선비', '역삼설비')
    bank_row('tx-insurance-2026-10-15', date(2026, 10, 15), 560000,
             'OUT', '식당 화재보험 갱신', '보험료', 'DB손해보험')
    # Ambiguous one-off debits with no rule keyword, left for the owner to classify on the review screen.
    for day, description, amount, party, category in (
            (date(2026, 7, 22), '타행이체 이지은', 150000, '이지은', '소모품'),
            (date(2026, 8, 4), 'ATM 현금출금', 300000, 'ATM 출금', '소모품'),
            (date(2026, 8, 11), '네이버페이 결제(소모품)', 89000, '네이버페이', '소모품'),
            (date(2026, 8, 18), '이체 한빛상사', 220000, '(주)한빛상사', '수선비'),
            (date(2026, 8, 21), '쿠팡 결제(소모품)', 45800, '쿠팡', '소모품'),
            (date(2026, 8, 27), '송금 이지은', 130000, '이지은', '소모품')):
        bank_row(f'tx-misc-{day}', day, amount, 'OUT', description, category, party)
    # A small-mart habit since August (Tue/Thu/Sat) and one bulk purchase "yesterday" (LARGE_EXPENSE
    # once the owner classifies this merchant on the review screen and the analysis runs again).
    for day in days(date(2026, 8, 1), cutoff - timedelta(days=1)):
        if day.weekday() in (1, 3, 5):
            bank_row(f'tx-misc-hanwoori-{day}', day, 28000 + day.toordinal() % 8 * 2000, 'OUT', '한우리마트', '소모품', '한우리마트')
    bank_row(f'tx-misc-hanwoori-{cutoff}', cutoff, 480000, 'OUT', '한우리마트', '소모품', '한우리마트')
    purchase('hc-ad-2025-11-04', date(2025, 11, 4), 400000, '네이버 플레이스 광고', '광고비', 'operations')
    purchase('hc-grinder-2026-06-09', date(2026, 6, 9), 1800000, '주방기기몰', '장비', 'operations')
    purchase('hc-check-approved', date(2025, 4, 8), 12000, '다이소', '소모품', 'operations')
    purchase('hc-check-cancelled', date(2025, 4, 8), 18000, '다이소', '소모품', 'operations', True)
    purchase('hc-pending-boundary', END, 7000, '주방용품 온라인몰', '소모품', 'operations')
    for direction, account in (('OUT', MAIN), ('IN', RESERVE)):
        bank_row('tx-transfer-'+direction, date(2025, 6, 30), 1000000, direction,
                 '예비계좌 내부이체', '계좌이체', '대표자 본인', account)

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
        bank_row('tx-'+rid, due, amount, 'OUT', CARD_BILLS[card],
                 '카드대금', CARD_ISSUERS[card][1])

    bank.sort(key=lambda tx: (tx['occurredDate'], tx['sourceRecordId']))
    balances = {a['externalAccountId']: a['openingBalance'] for a in accounts['cashAccounts']}
    for row in bank:
        balances[row['externalAccountId']] += row['amount'] * (1 if row['direction'] == 'IN' else -1)
        if balances[row['externalAccountId']] < 0:
            raise ValueError(f"Synthetic balance below zero on {row['occurredDate']} ({row['externalAccountId']})")
        row['balanceAfter'] = balances[row['externalAccountId']]
    next_loan = cutoff.replace(day=20)
    if next_loan <= cutoff:
        next_loan = (cutoff.replace(day=1) + timedelta(days=32)).replace(day=20)
    accounts['loanAccounts'] = [dict(externalLoanId='restaurant-loan', productName='KB국민은행 사업자 운전자금대출',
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
        amount = 720000 if month in (1, 7) else 540000
        tax_notices.append(dict(noticeId='tax-'+str(due)[:7], dueDate=str(due), amount=amount,
            title='부가가치세 예정고지', classification='SYNTHETIC_NOTICE', status='SCHEDULED'))
    evidence = dict(storeCode=STORE_CODE, sourceType='SYNTHETIC_DOCUMENTED_TEST_FIXTURE',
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
        expenseRecognitionNote='식자재 구매는 포장 단위 보충의 카드 지출이며 일별 소비원가와 다를 수 있습니다.',
        taxNote='가상 납부 고지 일정; 실제 세법 계산이나 세무 자문이 아닙니다.')

    return {'raw/accounts.json':accounts, 'raw/bank-transactions.json':{'transactions':bank},
        'raw/pos-sales.json':{'rows':pos}, 'raw/settlements.json':{'rows':settlements},
        'raw/planned-expenses.json':{'rows':[] if cutoff >= date(2026, 10, 15) else [dict(sourceRecordId='plan-insurance', dueDate='2026-10-15',
            amount=560000, title='식당 화재보험 갱신', category='보험료', status='PLANNED')]},
        'raw/held-cards.json':{'periodStart':str(START), 'periodEnd':str(cutoff), 'cards':cards},
        'raw/held-card-transactions.json':{'transactions':sorted(purchases, key=lambda t:(t['date'],t['sourceRecordId']))},
        'raw/held-card-bills.json':{'bills':bills}, 'raw/business-evidence.json':evidence,
        'calendar.json':dict(timeZone='Asia/Seoul', weeklyClosedDay='MONDAY',
            closedDates=[dict(date=str(d), reason='명절 휴무') for d in sorted(CLOSED)],
            note='매장 휴무 달력 (공휴일 정본 아님)'),
        'golden/monthly-ledger.json':{'months':summary},
        'golden/loan-schedule.json':{'openingOutstanding':opening_loan,'months':loan_schedule},
        'golden/card-reconciliation.json':{'bills':[dict(billRef=b['sourceRecordId'],
            transactionRefs=[t['sourceRecordId'] for t in purchases if t['billRef']==b['sourceRecordId']],
            amount=b['totalAmount'],bankPaymentRef=b['bankPaymentRef']) for b in bills]}}
