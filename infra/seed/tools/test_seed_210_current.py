"""Current-month observations stay separate from future contractual payments."""
import unittest
import hashlib
import json
from datetime import date
from cafe_seed_210 import build_ledger
from generate_cafe_auto_baseline import build


class CurrentCafeTest(unittest.TestCase):
    def test_boundary_purchase_is_one_time_but_its_unpaid_liability_is_preserved(self):
        files = build(date(2026, 9, 23))
        transactions = json.loads(files['raw/held-card-transactions.json'])['transactions']
        boundary = next(row for row in transactions if row['sourceRecordId'] == 'hc-pending-boundary')
        self.assertIs(True, boundary.get('oneTime'))
        self.assertEqual(7000, boundary['amount'])
        self.assertEqual('APPROVED', boundary['status'])
        self.assertFalse(boundary['billed'])
        cleaning = [row for row in transactions if row['categoryId'] == '청소용품']
        self.assertTrue(cleaning)
        self.assertTrue(all(not row.get('oneTime', False) for row in cleaning))

    def test_known_insurance_payment_is_documented_once_for_each_horizon(self):
        for as_of, due, source_ref in [
            (date(2026, 9, 23), '2026-10-15', 'plan-insurance'),
            (date(2026, 11, 1), '2027-10-15', 'plan-insurance-2027'),
        ]:
            with self.subTest(as_of=as_of):
                files = build(as_of)
                evidence = json.loads(files['raw/business-evidence.json'])
                plans = json.loads(files['raw/planned-expenses.json'])['rows']
                self.assertEqual([{
                    'sourceRef': source_ref, 'dueDate': due, 'amount': 480000,
                    'sourceCategory': '보험료', 'category': 'OPERATING_COST',
                    'status': 'PLANNED', 'recognition': 'ONE_TIME_ON_DUE_DATE',
                }], evidence.get('futureOtherPayments'))
                self.assertEqual([(source_ref, due, 480000)], [
                    (row['sourceRecordId'], row['dueDate'], row['amount']) for row in plans])
        files = build(date(2026, 10, 20))
        self.assertEqual([], json.loads(files['raw/business-evidence.json'])['futureOtherPayments'])
        bank = json.loads(files['raw/bank-transactions.json'])['transactions']
        paid = next(row for row in bank if row['sourceRecordId'] == 'tx-insurance-2026-10-15')
        self.assertTrue(paid['oneTime'])

    def test_dated_manifest_hashes_and_pending_week_are_honest(self):
        files = build(date(2026, 9, 23))
        manifest = json.loads(files['manifest.json'])
        self.assertEqual('2.2.20260923', manifest['seedVersion'])
        self.assertEqual('2026-09-22', manifest['period']['end'])
        self.assertEqual('2027-08-31', manifest['planningMonthlyEnd'])
        self.assertEqual(files, build(date(2026, 9, 23)))
        for entry in manifest['files']:
            self.assertEqual(hashlib.sha256(files[entry['path']]).hexdigest(), entry['sha256'])
        settlements = json.loads(files['raw/settlements.json'])['rows']
        self.assertTrue(all(date.fromisoformat(row['salesPeriodEnd']).weekday() == 6 for row in settlements))
        self.assertEqual('2026-09-20', max(row['salesPeriodEnd'] for row in settlements))
        self.assertFalse(any(name.startswith('golden/') for name in files))
        evidence = json.loads(files['raw/business-evidence.json'])
        self.assertEqual('SYNTHETIC_WEEKEND_ONLY', evidence['cashCalendarPolicy'])
        self.assertEqual('2027-08-31', evidence['documentedScheduleCoverage']['through'])
        loan = json.loads(files['raw/accounts.json'])['loanAccounts'][0]
        self.assertEqual('2029-11-20', loan['maturityAt'])

    def test_dated_late_settlement_has_matching_actual_bank_payment(self):
        files = build(date(2026, 9, 23))
        row = next(r for r in json.loads(files['raw/settlements.json'])['rows']
                   if r['sourceRecordId'] == 'stl-card-2026-08-17')
        self.assertEqual('2026-08-28', row['actualSettlementDate'])
        self.assertEqual(2, row['delayDays'])
        bank = json.loads(files['raw/bank-transactions.json'])['transactions']
        payment = next(r for r in bank if r['sourceRecordId'] == 'tx-' + row['sourceRecordId'])
        self.assertEqual(row['actualSettlementDate'], payment['occurredDate'])
        self.assertEqual(row['expectedNetAmount'], payment['amount'])

    def test_dated_repair_is_explicitly_one_time_not_a_recurring_inference(self):
        files = build(date(2026, 9, 23))
        bank = json.loads(files['raw/bank-transactions.json'])['transactions']
        repair = next(r for r in bank if r['sourceRecordId'] == 'tx-aircon-2025-07-17')
        self.assertIs(True, repair.get('oneTime'))
        rent = next(r for r in bank if r['sourceRecordId'] == 'tx-rent-2026-08')
        self.assertFalse(rent.get('oneTime', False))

    def test_september_observations_and_actual_payments_share_cutoff(self):
        data = build_ledger(observation_end=date(2026, 9, 22))
        bank = data['raw/bank-transactions.json']['transactions']
        cards = data['raw/held-card-transactions.json']['transactions']
        bills = data['raw/held-card-bills.json']['bills']
        self.assertEqual('2026-09-22', max(r['salesDate'] for r in data['raw/pos-sales.json']['rows']))
        self.assertTrue(all(r['occurredDate'] <= '2026-09-22' for r in bank))
        self.assertTrue(all(r['date'] <= '2026-09-22' for r in cards))
        self.assertTrue(all(r['billingDate'] <= '2026-09-22' for r in bills))
        self.assertEqual(2, len([r for r in bills if r['month'] == '2026-08' and r['status'] == 'PAID']))
        self.assertTrue(any(r['date'].startswith('2026-09') and not r['billed'] for r in cards))
        balances = {a['externalAccountId']: a['openingBalance'] for a in data['raw/accounts.json']['cashAccounts']}
        for row in bank:
            balances[row['externalAccountId']] += row['amount'] * (1 if row['direction'] == 'IN' else -1)
            self.assertEqual(balances[row['externalAccountId']], row['balanceAfter'])
        evidence = data['raw/business-evidence.json']
        self.assertEqual('2026-09-22', evidence['observationCutoff'])
        self.assertEqual('2026-10-20', evidence['futureLoanSchedule']['installments'][0]['dueDate'])
        self.assertEqual('2026-10-20', data['raw/accounts.json']['loanAccounts'][0]['nextRepaymentAt'])

    def test_before_monthly_loan_payment_keeps_remaining_obligation(self):
        data = build_ledger(observation_end=date(2026, 9, 18))
        future = data['raw/business-evidence.json']['futureLoanSchedule']
        self.assertEqual('2026-09-20', future['installments'][0]['dueDate'])
        self.assertEqual(data['raw/accounts.json']['loanAccounts'][0]['openingOutstanding'], future['contractualOpeningPrincipal'])
        self.assertFalse(any(r['sourceRecordId'] == 'tx-loan-principal-2026-09'
                             for r in data['raw/bank-transactions.json']['transactions']))

    def test_paid_insurance_does_not_remain_an_overdue_future_expense(self):
        data = build_ledger(observation_end=date(2026, 10, 19))
        insurance = [row for row in data['raw/bank-transactions.json']['transactions']
                     if row['sourceRecordId'] == 'tx-insurance-2026-10-15']
        self.assertEqual(1, len(insurance))
        self.assertEqual(480000, insurance[0]['amount'])
        self.assertEqual([], data['raw/planned-expenses.json']['rows'])

    def test_rejects_unreviewed_observation_dates(self):
        for cutoff in [date(2026, 8, 30), date(2026, 11, 1)]:
            with self.assertRaises(ValueError):
                build_ledger(observation_end=cutoff)


if __name__ == '__main__':
    unittest.main()
