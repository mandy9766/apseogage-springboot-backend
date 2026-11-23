"""Contract tests: mutations to period, card reconciliation or cash timing must fail."""
import hashlib
import importlib.util
import json
from collections import defaultdict
from datetime import date
from pathlib import Path
import unittest
import csv
import io

ROOT = Path(__file__).resolve().parents[3]


class Seed200Test(unittest.TestCase):
    def setUp(self):
        path = Path(__file__).with_name('generate_seed_200.py')
        self.assertTrue(path.exists(), '24개월 카드 Seed 생성기가 필요합니다')
        spec = importlib.util.spec_from_file_location('seed200', path)
        module = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(module)
        self.build = module.build
        self.module = module
        self.files = self.build()

    def test_pos_export_preserves_all_rows_and_closed_days(self):
        text = self.module.pos_csv(self.files)
        rows = list(csv.DictReader(io.StringIO(text)))
        raw = self.payload('raw/pos-sales.json')['rows']
        self.assertEqual(len(raw), len(rows))
        self.assertEqual(sum(r['netSalesAmount'] for r in raw), sum(int(r['순매출금액']) for r in rows))
        self.assertTrue(all(r['영업여부'] == 'N' for r in rows if r['영업일자'] == '2025-02-04'))

    def payload(self, path):
        return json.loads(self.files[path])

    def test_24_complete_months_and_determinism(self):
        m = self.payload('manifest.json')
        self.assertEqual({'start': '2024-09-01', 'end': '2026-08-31'}, m['period'])
        self.assertEqual(2, m['inputSchemaVersion'])
        self.assertEqual(self.files, self.build())
        pos = self.payload('raw/pos-sales.json')['rows']
        self.assertEqual(24, len({r['salesDate'][:7] for r in pos}))
        self.assertEqual(730 * 4, len(pos))
        for entry in m['files']:
            self.assertEqual(entry['sha256'], hashlib.sha256(self.files[entry['path']]).hexdigest())

    def test_cards_cover_24_months_and_reconcile_without_duplicate_bank_costs(self):
        cards = self.payload('raw/held-cards.json')['cards']
        txs = self.payload('raw/held-card-transactions.json')['transactions']
        bills = self.payload('raw/held-card-bills.json')['bills']
        bank = self.payload('raw/bank-transactions.json')['transactions']
        self.assertEqual(2, len(cards))
        self.assertTrue(any(t['status'] == 'CANCELLED' for t in txs))
        self.assertTrue(any(not t['billed'] for t in txs if t['status'] == 'APPROVED'))
        for card in cards:
            rows = [t for t in txs if t['cardRef'] == card['cardRef']]
            self.assertEqual(24, len({r['date'][:7] for r in rows}))
            cb = [b for b in bills if b['cardRef'] == card['cardRef']]
            self.assertEqual(sum(t['amount'] for t in rows if t['status'] == 'APPROVED' and t['billed']),
                             sum(b['totalAmount'] for b in cb))
        by_id = {b['sourceRecordId']: b for b in bank}
        for b in bills:
            linked = [t for t in txs if t.get('billRef') == b['sourceRecordId'] and t['status'] == 'APPROVED']
            self.assertEqual(b['totalAmount'], sum(t['amount'] for t in linked))
            if b['status'] == 'PAID':
                payment = by_id[b['bankPaymentRef']]
                self.assertEqual(b['totalAmount'], payment['amount'])
                self.assertEqual(b['paymentDate'], payment['occurredDate'])
            else:
                self.assertIsNone(b['bankPaymentRef'])
        self.assertFalse(any(t.get('purchaseRef') for t in bank))

    def test_cash_balances_and_sales_equations(self):
        accounts = self.payload('raw/accounts.json')['cashAccounts']
        balances = {a['externalAccountId']: a['openingBalance'] for a in accounts}
        bank = self.payload('raw/bank-transactions.json')['transactions']
        self.assertEqual(len(bank), len({t['sourceRecordId'] for t in bank}))
        for t in bank:
            self.assertLessEqual(t['occurredDate'], '2026-08-31')
            self.assertGreaterEqual(t['occurredDate'], '2024-09-01')
            balances[t['externalAccountId']] += t['amount'] * (1 if t['direction'] == 'IN' else -1)
            self.assertEqual(balances[t['externalAccountId']], t['balanceAfter'])
            self.assertGreaterEqual(t['balanceAfter'], 0)
        for r in self.payload('raw/pos-sales.json')['rows']:
            self.assertEqual(r['grossSalesAmount'] - r['cancelAmount'] - r['refundAmount'], r['netSalesAmount'])
            if date.fromisoformat(r['salesDate']).weekday() == 0:
                self.assertEqual(0, r['netSalesAmount'])
        self.assertLessEqual(balances['cafe-operating'], 30000000, '시연 잔액이 과도하게 쌓이면 계획 위험 비교가 무의미해짐')
        for s in self.payload('raw/settlements.json')['rows']:
            self.assertEqual(s['grossAmount'] - s['deductionAmount'], s['expectedNetAmount'])
            self.assertEqual(s['deductionAmount'], sum(s['deductionBreakdown'].values()))

    def test_named_events_and_old_fixtures_unchanged(self):
        bank = self.payload('raw/bank-transactions.json')['transactions']
        card = self.payload('raw/held-card-transactions.json')['transactions']
        events = {t['sourceRecordId']: t for t in bank + card}
        self.assertEqual(850000, events['tx-aircon-2025-07-17']['amount'])
        self.assertEqual(350000, events['hc-ad-2025-11-04']['amount'])
        self.assertEqual(1200000, events['hc-grinder-2026-06-09']['amount'])
        self.assertEqual(12000, events['hc-check-approved']['amount'])
        self.assertEqual('CANCELLED', events['hc-check-cancelled']['status'])
        before = {str(p): hashlib.sha256(p.read_bytes()).hexdigest() for v in ('1.0.0', '1.1.0')
                  for p in (ROOT / 'infra/seed' / v).rglob('*') if p.is_file()}
        self.build()
        self.assertEqual(before, {p: hashlib.sha256(Path(p).read_bytes()).hexdigest() for p in before})


if __name__ == '__main__':
    unittest.main()
