"""Safety and normalization checks for the one-business administrative import."""
from datetime import date
from pathlib import Path
import tempfile
import unittest

from apply_cafe_demo import generate, load_fixture, public_id, quote
from generate_cafe_anomaly import build


class CafeAdminImportTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.directory = Path(self.temp.name)
        for name, payload in build(date(2026, 9, 23)).items():
            path = self.directory / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(payload)

    def test_complete_sources_without_fabricated_analysis_or_ownership(self):
        sql, summary = generate(self.directory, "/retained/cafe", True, True)
        self.assertEqual((1176, 3008, 461, 168), tuple(summary[k] for k in
                         ["bankEvents", "posRows", "cardTransactions", "cardBills"]))
        self.assertTrue(sql.endswith("ROLLBACK;\n"))
        for table in ["account_verification", "sync_job", "financial_twin_version",
                      "anomaly_detection", "held_card_evidence_revision"]:
            self.assertNotIn("INSERT INTO financial." + table + " ", sql)
        self.assertEqual(1176, sql.count("INSERT INTO financial.cash_flow_event "))
        self.assertEqual(3008, sql.count("INSERT INTO financial.pos_daily_sales "))
        self.assertEqual(2, sql.count("'UNVERIFIED'"))
        self.assertNotIn("'VERIFIED'", sql)
        self.assertIn("'UNKNOWN'", sql)
        self.assertIn("'TEST_FIXTURE'", sql)
        self.assertIn("core.store WHERE business_id=4 AND store_id=3", sql)
        self.assertIn("Replacement preflight differs from reviewed 99 rows", sql)

    def test_default_mode_does_not_delete(self):
        sql, _ = generate(self.directory, "/retained/cafe")
        self.assertNotIn("DELETE FROM", sql)
        self.assertTrue(sql.endswith("COMMIT;\n"))

    def test_manifest_rejects_modified_bank_input(self):
        path = self.directory / "raw/bank-transactions.json"
        path.write_bytes(path.read_bytes() + b" ")
        with self.assertRaisesRegex(ValueError, "checksum mismatch"):
            load_fixture(self.directory)

    def test_synthetic_activation_only_updates_new_accounts_and_is_audited(self):
        sql, summary = generate(self.directory, "/retained/cafe", True, True, True)
        self.assertTrue(summary["accountsVerified"])
        self.assertEqual(2, sql.count("UPDATE financial.financial_account a SET verification_status='VERIFIED'"))
        self.assertIn("a.financial_account_id=account_id AND a.data_source_id=ds", sql)
        self.assertIn("d.seed_version='2.1.20260923'", sql)
        self.assertIn('"syntheticFixtureNotExternalOwnership":true', sql)
        self.assertIn("INSERT INTO core.audit_log", sql)
        self.assertIn("financial.twin_build_job WHERE business_id=4 AND store_id=3", sql)
        self.assertNotIn("INSERT INTO financial.account_verification", sql)
        with self.assertRaisesRegex(ValueError, "reviewed replacement"):
            generate(self.directory, "/retained/cafe", activate_synthetic_accounts=True)

    def test_sql_strings_and_public_ids(self):
        self.assertEqual("'x''; DELETE FROM x;--'", quote("x'; DELETE FROM x;--"))
        self.assertRegex(public_id("cfe", "input"), r"^cfe_[0-7][0-9A-HJKMNP-TV-Z]{25}$")
        self.assertEqual(public_id("cfe", "input"), public_id("cfe", "input"))


if __name__ == "__main__":
    unittest.main()
