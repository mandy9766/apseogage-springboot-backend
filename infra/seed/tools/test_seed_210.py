"""Contracts for the 2.1.0 synthetic cafe source ledger."""
import hashlib
import importlib.util
import json
import sys
from collections import defaultdict
from datetime import date
from pathlib import Path
import unittest


ROOT = Path(__file__).resolve().parents[3]


class Seed210Test(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        source = Path(__file__).with_name('generate_seed_210.py')
        assert source.exists(), '2.1.0 generator is required'
        sys.path.insert(0, str(source.parent))
        spec = importlib.util.spec_from_file_location('seed210', source)
        cls.generator = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(cls.generator)
        cls.files = cls.generator.build()

    def payload(self, name):
        return json.loads(self.files[name])

    def test_period_manifest_and_input_provenance(self):
        manifest = self.payload('manifest.json')
        self.assertEqual({'start': '2024-09-01', 'end': '2026-08-31'}, manifest['period'])
        self.assertEqual('INPUT', next(f['scope'] for f in manifest['files'] if f['path'] == 'raw/business-evidence.json'))
        self.assertEqual(self.files, self.generator.build())
        self.assertEqual(set(self.files) - {'manifest.json'}, {f['path'] for f in manifest['files']})
        for entry in manifest['files']:
            self.assertEqual(hashlib.sha256(self.files[entry['path']]).hexdigest(), entry['sha256'])
        rows = self.payload('raw/pos-sales.json')['rows']
        self.assertEqual(730 * 4, len(rows))
        self.assertEqual(24, len({r['salesDate'][:7] for r in rows}))
        self.assertTrue(all(r['netSalesAmount'] == 0 for r in rows if date.fromisoformat(r['salesDate']).weekday() == 0))

    def test_sales_orders_settlement_and_bank_receipts_reconcile(self):
        pos = self.payload('raw/pos-sales.json')['rows']
        bank = {r['sourceRecordId']: r for r in self.payload('raw/bank-transactions.json')['transactions']}
        settlements = self.payload('raw/settlements.json')['rows']
        self.assertTrue(any(r['refundAmount'] for r in pos))
        for r in pos:
            self.assertEqual(r['grossSalesAmount'] - r['cancelAmount'] - r['refundAmount'], r['netSalesAmount'])
            self.assertGreaterEqual(r['orderCount'], 0)
        self.assertTrue(any(s['actualSettlementDate'] is None for s in settlements))
        self.assertTrue(any(s['delayed'] for s in settlements))
        for s in settlements:
            methods = {'DELIVERY_APP'} if s['paymentChannel'] == 'DELIVERY' else {'CARD', 'EASY_PAY'}
            source_total = sum(r['netSalesAmount'] for r in pos
                               if s['salesPeriodStart'] <= r['salesDate'] <= s['salesPeriodEnd']
                               and r['paymentMethod'] in methods)
            self.assertEqual(source_total, s['grossAmount'])
            self.assertEqual(s['grossAmount'] - s['deductionAmount'], s['expectedNetAmount'])
            self.assertEqual(sum(s['deductionBreakdown'].values()), s['deductionAmount'])
            if s['actualSettlementDate']:
                payment = bank['tx-' + s['sourceRecordId']]
                self.assertEqual((s['expectedNetAmount'], s['actualSettlementDate'], 'IN'),
                                 (payment['amount'], payment['occurredDate'], payment['direction']))

    def test_nearby_same_weekday_order_traffic_varies_with_fixed_season_and_trend(self):
        pos = self.payload('raw/pos-sales.json')['rows']
        saturdays = ('2025-07-05', '2025-07-12', '2025-07-19', '2025-07-26')
        orders = [sum(row['orderCount'] for row in pos if row['salesDate'] == day)
                  for day in saturdays]
        self.assertGreater(len(set(orders)), 1, orders)
        self.assertLessEqual(max(orders) - min(orders), 25)

    def test_monthly_card_bills_and_cutoff(self):
        card_source = self.payload('raw/held-cards.json')
        self.assertEqual(('2024-09-01', '2026-08-31'),
                         (card_source['periodStart'], card_source['periodEnd']))
        cards = card_source['cards']
        txs = self.payload('raw/held-card-transactions.json')['transactions']
        bills = self.payload('raw/held-card-bills.json')['bills']
        bank = {r['sourceRecordId']: r for r in self.payload('raw/bank-transactions.json')['transactions']}
        self.assertEqual(2, len(cards))
        self.assertEqual(24 * 2, len(bills))
        self.assertEqual(24 * 2, len({(b['cardRef'], b['month']) for b in bills}))
        self.assertTrue(any(t['status'] == 'CANCELLED' for t in txs))
        self.assertTrue(any(t['status'] == 'APPROVED' and not t['billed'] for t in txs))
        self.assertTrue(any(b['status'] == 'UNPAID' for b in bills))
        for b in bills:
            self.assertIn(b['week'], range(1, 6))
            linked = [t for t in txs if t['billRef'] == b['sourceRecordId']]
            self.assertEqual(b['totalAmount'], sum(t['amount'] for t in linked))
            self.assertTrue(all(t['status'] == 'APPROVED' for t in linked))
            if b['status'] == 'PAID':
                payment = bank[b['bankPaymentRef']]
                self.assertEqual((b['totalAmount'], b['paymentDate'], 'OUT'),
                                 (payment['amount'], payment['occurredDate'], payment['direction']))
            else:
                self.assertIsNone(b['bankPaymentRef'])
        self.assertTrue(all(t['billRef'] is None for t in txs if t['status'] == 'CANCELLED'))

    def test_cash_loan_liabilities_and_evidence_boundary(self):
        accounts = self.payload('raw/accounts.json')
        bank = self.payload('raw/bank-transactions.json')['transactions']
        balances = {a['externalAccountId']: a['openingBalance'] for a in accounts['cashAccounts']}
        self.assertEqual(2, len(balances))
        self.assertEqual(len(bank), len({r['sourceRecordId'] for r in bank}))
        for row in bank:
            self.assertTrue('2024-09-01' <= row['occurredDate'] <= '2026-08-31')
            balances[row['externalAccountId']] += row['amount'] * (1 if row['direction'] == 'IN' else -1)
            self.assertEqual(balances[row['externalAccountId']], row['balanceAfter'])
            self.assertGreaterEqual(row['balanceAfter'], 0)
        self.assertTrue({'대출원금', '대출이자', '사업주인출', '계좌이체', '세금납부'} <= {r['category'] for r in bank})
        evidence = self.payload('raw/business-evidence.json')
        self.assertEqual('SOURCE_DOCUMENTED', evidence['basis'])
        self.assertEqual('TEST_FIXTURE', evidence['provenance'])
        self.assertEqual('2026-08-31', evidence['observationCutoff'])
        self.assertIn('futureLoanSchedule', evidence)
        self.assertNotIn('cashRisk', evidence)
        self.assertNotIn('consumerReady', evidence)
        loan = self.payload('golden/loan-schedule.json')
        self.assertEqual('2026-09-20', accounts['loanAccounts'][0]['nextRepaymentAt'])
        outstanding = loan['openingOutstanding']
        for row in loan['months']:
            outstanding -= row['principal']
            self.assertEqual(outstanding, row['outstanding'])
        self.assertEqual(outstanding, accounts['loanAccounts'][0]['openingOutstanding'])


if __name__ == '__main__':
    unittest.main()
