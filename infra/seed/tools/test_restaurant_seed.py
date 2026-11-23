"""싸피식당 restaurant ledger keeps the automatic-baseline source contract and looks like a restaurant."""
import csv
import hashlib
import io
import json
import re
import unittest
from datetime import date
from pathlib import Path

from generate_cafe_auto_baseline import build
from generate_seed_200 import pos_csv
import restaurant_seed

ROOT = Path(__file__).resolve().parents[3]
FINANCIAL = ROOT / 'backend/financial-service/src/main/java/com/ssafy/apseogage/financial'
AS_OF = date(2026, 9, 26)
FORBIDDEN = ('합성', '시연', '테스트', '카페', 'materials', 'operations', 'CARD', 'DELIVERY')


def estimator_categories():
    """Every category the automatic estimator accepts: its Korean map keys and its code sets."""
    source = (FINANCIAL / 'twin/domain/AutomaticBaselineEstimator.java').read_text(encoding='utf-8')
    names = set(re.findall(r'Map\.entry\("([^"]+)","[A-Z_]+"\)', source))
    for block in re.findall(r'(?:OPERATING|NON_OPERATING)=Set\.of\(([^)]*)\)', source):
        names |= set(re.findall(r'"([A-Z_]+)"', block))
    return names


def keyword_rule():
    """A replica of GeneralClassificationPolicy.rule for BANK rows, read from its vocabulary."""
    source = (FINANCIAL / 'transaction/domain/GeneralClassificationPolicy.java').read_text(encoding='utf-8')
    expense = dict(re.findall(r'Map\.entry\("([^"]+)", "([A-Z_]+)"\)', source))
    extra = re.search(r'Stream\.of\(("대출".*?)\)\)', source, re.S).group(1)
    words = set(expense) | set(re.findall(r'"([^"]+)"', extra))

    def rule(description, direction):
        found = [w for w in words if w in description]
        if any(w in ('대출', '원리금', '상환', '원금') for w in found):
            return None
        if any(w in ('정산', '카드정산', '배달정산') for w in found):
            return None
        candidates = set()
        for w in found:
            if direction == 'OUT' and w in expense:
                candidates.add(expense[w])
            if direction == 'IN' and w in ('매출', '카드매출'):
                candidates.add('SALES')
            if w == '내부이체':
                candidates.add('INTERNAL_TRANSFER')
            if direction == 'IN' and w == '사업주입금':
                candidates.add('OWNER_INJECTION')
            if direction == 'OUT' and w == '사업주출금':
                candidates.add('OWNER_WITHDRAWAL')
        return next(iter(candidates)) if len(candidates) == 1 else None
    return rule


class RestaurantSeedTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.files = build(AS_OF, 'restaurant')
        cls.data = {name: json.loads(content) for name, content in cls.files.items()}

    def test_same_date_builds_identical_bytes_and_manifest_hashes_match(self):
        again = build(AS_OF, 'restaurant')
        self.assertEqual(self.files, again)
        manifest = self.data['manifest.json']
        self.assertEqual('2.2.20260926', manifest['seedVersion'])
        self.assertEqual(restaurant_seed.STORE_CODE, manifest['storeCode'])
        for entry in manifest['files']:
            self.assertEqual(hashlib.sha256(self.files[entry['path']]).hexdigest(), entry['sha256'], entry['path'])

    def test_cafe_profile_is_the_default(self):
        self.assertEqual(build(AS_OF), build(AS_OF, 'cafe'))

    def test_visible_names_read_as_a_restaurant(self):
        d = self.data
        visible = [a['bankName'] for a in d['raw/accounts.json']['cashAccounts']]
        visible += [l['productName'] for l in d['raw/accounts.json']['loanAccounts']]
        for row in d['raw/bank-transactions.json']['transactions']:
            visible += [row['description'], row['counterpartyName'] or '']
        for card in d['raw/held-cards.json']['cards']:
            visible += [card['issuerName'], card['name']]
        visible += [t['merchantName'] for t in d['raw/held-card-transactions.json']['transactions']]
        visible += [r['title'] for r in d['raw/planned-expenses.json']['rows']]
        visible += [t['title'] for t in d['raw/business-evidence.json']['taxNotices']]
        visible += [c['reason'] for c in d['calendar.json']['closedDates']] + [d['calendar.json']['note']]
        leaks = sorted({text for text in visible for word in FORBIDDEN if word in text})
        self.assertEqual([], leaks)

    def test_every_cost_category_is_accepted_by_the_automatic_estimator(self):
        accepted = estimator_categories()
        self.assertIn('MATERIAL_COST', accepted)
        cards = {t['categoryName'] for t in self.data['raw/held-card-transactions.json']['transactions']}
        bank = {r['category'] for r in self.data['raw/bank-transactions.json']['transactions']}
        self.assertEqual(set(), (cards | bank) - accepted)
        materials = [t for t in self.data['raw/held-card-transactions.json']['transactions'] if t['cardRef'] == 'materials']
        self.assertTrue(materials)
        self.assertEqual({'MATERIAL_COST'}, {t['categoryName'] for t in materials})

    def test_material_cost_is_a_restaurant_share_of_sales_in_each_of_the_last_three_months(self):
        sales, food = {}, {}
        for row in self.data['raw/pos-sales.json']['rows']:
            sales[row['salesDate'][:7]] = sales.get(row['salesDate'][:7], 0) + row['netSalesAmount']
        for t in self.data['raw/held-card-transactions.json']['transactions']:
            if t['categoryName'] == 'MATERIAL_COST' and t['status'] == 'APPROVED':
                food[t['date'][:7]] = food.get(t['date'][:7], 0) + t['amount']
        for month in ('2026-06', '2026-07', '2026-08'):
            with self.subTest(month=month):
                self.assertTrue(0.25 <= food[month] / sales[month] <= 0.40)

    def test_bank_rows_classify_by_keyword_except_debt_and_owner_review(self):
        rule = keyword_rule()
        left = sorted({row['description'] for row in self.data['raw/bank-transactions.json']['transactions']
                       if rule(row['description'], row['direction']) is None})
        # 운영 카드대금은 (소모품) 적요로 변동비 규칙에 걸린다. AI 가 금융비용으로 잘못 고르던 행이다 (2026-09-26 리허설).
        # 사장님이 직접 고를 거래는 4건(ATM·이지은 2건·한빛상사)만 남긴다 — 같은 이름 두 건은 한 번에 분류하는 흐름을 보인다. 네이버페이·쿠팡은 (소모품) 으로 규칙에 건다.
        # 한우리마트는 AI 가 식자재로 제안하고 사용자가 확정해야 큰 지출 알림이 뜬다. 대출은 원금·이자를 한 토큰으로 정하지 않는다.
        self.assertEqual(['ATM 현금출금', '대출 원금 상환', '대출 이자 납부', '송금 이지은', '이체 한빛상사', '타행이체 이지은',
                          '한우리마트'], left)

    def test_owner_review_debits_are_one_time_and_outside_recurring_costs(self):
        misc = [r for r in self.data['raw/bank-transactions.json']['transactions'] if r['sourceRecordId'].startswith('tx-misc-')]
        self.assertEqual(6, len([r for r in misc if 'hanwoori' not in r['sourceRecordId']]))
        self.assertEqual(2, len([r for r in misc if r['counterpartyName'] == '이지은']))
        self.assertTrue(all(r['oneTime'] is True and r['direction'] == 'OUT' for r in misc))

    def test_balances_never_drop_below_the_demo_minimum_reserve(self):
        rows = self.data['raw/bank-transactions.json']['transactions']
        operating = [r['balanceAfter'] for r in rows if r['externalAccountId'] == restaurant_seed.MAIN]
        self.assertGreaterEqual(min(operating), 5000000)
        self.assertGreaterEqual(min(r['balanceAfter'] for r in rows), 0)

    def test_fixed_costs_are_steady_over_the_last_three_months(self):
        rows = self.data['raw/bank-transactions.json']['transactions']
        for prefix in ('tx-rent-', 'tx-payroll-0-', 'tx-payroll-1-', 'tx-payroll-2-', 'tx-owner-'):
            amounts = [r['amount'] for r in rows if r['sourceRecordId'] in {prefix + m for m in ('2026-06', '2026-07', '2026-08')}]
            with self.subTest(prefix=prefix):
                self.assertEqual(3, len(amounts))
                self.assertLessEqual(max(amounts), min(amounts) * 1.15)

    def test_pos_export_covers_every_observed_day(self):
        rows = list(csv.reader(io.StringIO(pos_csv(self.files))))
        self.assertEqual(['영업일자', '결제수단', '총매출금액', '취소금액', '환불금액', '순매출금액', '주문건수', '영업여부'], rows[0])
        self.assertEqual(len(self.data['raw/pos-sales.json']['rows']), len(rows) - 1)
        self.assertEqual('2026-09-25', max(r[0] for r in rows[1:]))

    def test_insurance_and_loan_references_use_the_restaurant_profile(self):
        evidence = self.data['raw/business-evidence.json']
        self.assertEqual([('plan-insurance', '2026-10-15', 560000, '보험료')],
                         [(r['sourceRef'], r['dueDate'], r['amount'], r['sourceCategory']) for r in evidence['futureOtherPayments']])
        refs = [r['sourceRef'] for r in evidence['futureLoanSchedule']['installments']]
        self.assertTrue(refs and all(ref.startswith('loan-restaurant-') for ref in refs))


class RestaurantAnomalyTest(unittest.TestCase):
    """AnomalyDetectionService judges "yesterday" (the observation cutoff) at the analysis date."""

    def test_both_demo_analysis_dates_trigger_sales_drop_and_large_expense_yesterday(self):
        for as_of in (date(2026, 9, 25), date(2026, 9, 28)):
            with self.subTest(as_of=as_of):
                data = {k: json.loads(v) for k, v in build(as_of, 'restaurant').items()}
                yesterday = date.fromordinal(as_of.toordinal() - 1)
                days = {}
                for r in data['raw/pos-sales.json']['rows']:
                    d = days.setdefault(r['salesDate'], dict(amount=0, open=r['businessDay'], channels=set()))
                    d['amount'] += r['netSalesAmount']
                    d['channels'].add(r['paymentMethod'])
                current = days[str(yesterday)]
                self.assertTrue(current['open'])
                samples = [days[str(date.fromordinal(yesterday.toordinal() - 7 * i))] for i in range(1, 5)]
                samples = [s['amount'] for s in samples if s['open'] and s['channels'] == current['channels']]
                self.assertGreaterEqual(len(samples), 3)
                self.assertLessEqual(current['amount'] * len(samples), sum(samples) * 0.85)   # SALES_DROP -15%

                mart = [r for r in data['raw/bank-transactions.json']['transactions'] if r['counterpartyName'] == '한우리마트']
                big = [r for r in mart if r['occurredDate'] == str(yesterday)]
                window = sorted(r['amount'] for r in mart
                                if str(date.fromordinal(yesterday.toordinal() - 28)) <= r['occurredDate'] < str(yesterday))
                median = (window[len(window) // 2] + window[(len(window) - 1) // 2]) / 2
                self.assertEqual(1, len(big))
                self.assertGreaterEqual(len(window), 10)                                       # LARGE_EXPENSE samples
                self.assertTrue(big[0]['amount'] >= 100000 and big[0]['amount'] >= median * 3)

    def test_history_before_the_cutoff_week_is_shared_by_both_demo_folders(self):
        a = {k: json.loads(v) for k, v in build(date(2026, 9, 25), 'restaurant').items()}
        b = {k: json.loads(v) for k, v in build(date(2026, 9, 28), 'restaurant').items()}
        pos = lambda d: [r for r in d['raw/pos-sales.json']['rows'] if r['salesDate'] < '2026-09-24']
        self.assertEqual(pos(a), pos(b))


if __name__ == '__main__':
    unittest.main()
