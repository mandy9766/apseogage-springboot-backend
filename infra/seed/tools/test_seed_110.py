import hashlib
import importlib.util
import json
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[3]

class Seed110Test(unittest.TestCase):
    def test_version_preserves_ledger_and_has_independent_scope_anchors(self):
        spec = importlib.util.spec_from_file_location("seed110", Path(__file__).with_name("generate_seed_110.py"))
        module = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(module)
        before = {p.relative_to(ROOT / "infra/seed/1.0.0").as_posix(): hashlib.sha256(p.read_bytes()).hexdigest()
                  for p in (ROOT / "infra/seed/1.0.0").rglob("*") if p.is_file()}
        files = module.build()
        old = json.loads((ROOT / "infra/seed/1.0.0/raw/bank-transactions.json").read_text(encoding="utf-8"))["transactions"]
        rows = json.loads(files["raw/bank-transactions.json"])["transactions"]
        self.assertEqual(226, len(rows))
        for a,b in zip(old,rows):
            self.assertEqual({k:v for k,v in a.items() if k != "counterpartyName"},
                             {k:v for k,v in b.items() if k != "counterpartyName"})
        material = [r for r in rows if r["sourceRecordId"].startswith("tx-material-")]
        self.assertEqual(23, len(material))
        self.assertEqual(74962800, sum(r["amount"] for r in material))
        self.assertGreater(len({r["counterpartyName"] for r in material}), 1)
        self.assertTrue(any(r["counterpartyName"] is None for r in rows))
        expected = json.loads(files["golden/transaction-review.json"])
        self.assertEqual(23, expected["sameMerchant"]["count"])
        self.assertEqual(74962800, expected["sameMerchant"]["amount"])
        manifest = json.loads(files["manifest.json"])
        self.assertEqual("1.1.0", manifest["seedVersion"])
        for entry in manifest["files"]:
            self.assertEqual(entry["sha256"], hashlib.sha256(files[entry["path"]]).hexdigest())
        for name,digest in before.items():
            self.assertEqual(digest, hashlib.sha256((ROOT / "infra/seed/1.0.0" / name).read_bytes()).hexdigest())
        self.assertEqual(files, module.build())

if __name__ == "__main__":
    unittest.main()
