"""A follow-up is input evidence, never an inserted alert or a relaxed detector."""
import json
import unittest
import subprocess
import sys
import tempfile
from pathlib import Path
from datetime import date, timedelta
import generate_seed_200


class CafeAnomalyTest(unittest.TestCase):
    def build(self, day):
        from generate_cafe_anomaly import build
        return {n: json.loads(b) for n, b in build(day).items() if n.endswith('.json')}

    def test_business_day_drop_and_large_expense_have_independent_evidence(self):
        data = self.build(date(2026, 9, 23))
        rows = data['raw/pos-sales.json']['rows']
        current = sum(r['netSalesAmount'] for r in rows if r['salesDate'] == '2026-09-22')
        samples = [sum(r['netSalesAmount'] for r in rows if r['salesDate'] == str(date(2026, 9, 22)-timedelta(weeks=i))) for i in range(1, 5)]
        self.assertLessEqual(current * 4 * 100, sum(samples) * 85)
        tx = data['raw/bank-transactions.json']['transactions']
        normal = [r for r in tx if r['sourceRecordId'].startswith('demo-small-')]
        large = next(r for r in tx if r['sourceRecordId'] == 'demo-large-expense')
        self.assertEqual([30000] * 10, [r['amount'] for r in normal])
        self.assertEqual(('2026-09-22', 330000), (large['occurredDate'], large['amount']))
        self.assertEqual('2026-09-22', data['manifest.json']['period']['end'])

    def test_closed_monday_remains_closed_and_has_no_sales_alert_expectation(self):
        data = self.build(date(2026, 9, 22))
        rows = [r for r in data['raw/pos-sales.json']['rows'] if r['salesDate'] == '2026-09-21']
        self.assertEqual(4, len(rows))
        self.assertTrue(all(not r['businessDay'] and r['netSalesAmount'] == 0 for r in rows))
        self.assertNotIn('SALES_DROP', data['demo/scenario.json']['expectedAlertTypes'])

    def test_balances_and_future_observation_boundary(self):
        data = self.build(date(2026, 9, 23))
        balances = {a['externalAccountId']: a['openingBalance'] for a in data['raw/accounts.json']['cashAccounts']}
        for r in data['raw/bank-transactions.json']['transactions']:
            self.assertLess(r['occurredDate'], '2026-09-23')
            balances[r['externalAccountId']] += r['amount'] * (1 if r['direction'] == 'IN' else -1)
            self.assertEqual(balances[r['externalAccountId']], r['balanceAfter'])
        self.assertTrue(all(v >= 0 for v in balances.values()))

    def test_repeatable_separate_version_and_legacy_preservation(self):
        before = generate_seed_200.build()
        a = self.build(date(2026, 9, 23))
        self.assertEqual(a, self.build(date(2026, 9, 23)))
        self.assertEqual('2.1.20260923', a['manifest.json']['seedVersion'])
        self.assertEqual(before, generate_seed_200.build())
        self.assertEqual(json.loads(before['raw/held-card-transactions.json']), a['raw/held-card-transactions.json'])

    def test_outside_supported_demo_window_is_rejected_not_silently_stale(self):
        for day in [date(2026, 8, 31), date(2026, 9, 21), date(2027, 1, 1)]:
            with self.assertRaises(ValueError):
                self.build(day)

    def test_historical_bank_rows_are_unchanged(self):
        historical = json.loads(generate_seed_200.build()['raw/bank-transactions.json'])['transactions']
        rows = self.build(date(2026, 9, 22))['raw/bank-transactions.json']['transactions']
        self.assertEqual(historical, [r for r in rows if r['occurredDate'] <= '2026-08-31'])

    def test_cli_reserves_directory_and_refuses_to_rewrite_previous_hash(self):
        with tempfile.TemporaryDirectory() as directory:
            output = Path(directory)/'fixture'
            command = [sys.executable, str(Path(__file__).with_name('generate_cafe_anomaly.py')),
                       '--as-of', '2026-09-23', '--output', str(output)]
            first = subprocess.run(command, capture_output=True)
            self.assertEqual(0, first.returncode, first.stderr)
            before = (output/'manifest.json').read_bytes()
            self.assertNotEqual(0, subprocess.run(command, capture_output=True).returncode)
            self.assertEqual(before, (output/'manifest.json').read_bytes())
            self.assertTrue((output/'pos-import.csv').is_file())
