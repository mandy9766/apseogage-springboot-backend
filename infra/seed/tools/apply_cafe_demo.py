"""Generate (never execute) the explicitly authorized business 4 cafe source import.

No external ownership verification, ready flags, Twin, forecast, or alert writes.
Explicit synthetic account activation is audited as fixture assignment, never as
external ownership verification, and is limited to accounts inserted by this run.
Optional replacement deletes exactly the reviewed 99 old source/POS/cash rows.
The operator must back up the approved store before executing SQL.
Bank normalization mirrors BankTransactionNormalizer; POS normalization is left to
the existing batch sweep. Held cards are stored evidence only: no fictitious sync
job/revision is created, so they are not included in baseline evidence yet.
"""
import argparse
import base64
import datetime as dt
import hashlib
import hmac
import json
from pathlib import Path
import unicodedata

BUSINESS = 4
STORE = 3
STORE_PUBLIC = "str_01M31BM6EADG0B0VD6YFY3AZHS"


def compact(value):
    return json.dumps(value, ensure_ascii=False, separators=(",", ":"))


def quote(value):
    if value is None:
        return "NULL"
    if isinstance(value, bool):
        return "true" if value else "false"
    if isinstance(value, (int, float)):
        return str(value)
    return "'" + str(value).replace("'", "''") + "'"


def public_id(prefix, material):
    # Deterministic 128-bit Crockford identifier, accepted by PublicId.
    value = int.from_bytes(hashlib.sha256(material.encode()).digest()[:16], "big")
    alphabet = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
    chars = []
    for _ in range(26):
        chars.append(alphabet[value & 31])
        value >>= 5
    return prefix + "_" + "".join(reversed(chars))


def load_fixture(directory):
    manifest_bytes = (directory / "manifest.json").read_bytes()
    manifest = json.loads(manifest_bytes)
    if manifest["seedVersion"] != "2.1.20260923":
        raise ValueError("Only reviewed 2.1.20260923 is authorized")
    for entry in manifest["files"]:
        file = (directory / entry["path"]).resolve()
        if not file.is_relative_to(directory.resolve()):
            raise ValueError("Manifest path escapes fixture")
        payload = file.read_bytes()
        if len(payload) != entry["bytes"] or hashlib.sha256(payload).hexdigest() != entry["sha256"]:
            raise ValueError("Fixture checksum mismatch: " + entry["path"])
    return manifest, hashlib.sha256(manifest_bytes).hexdigest()


def generate(directory, artifact_uri, replace_existing=False, dry_run=False, activate_synthetic_accounts=False):
    if activate_synthetic_accounts and not replace_existing:
        raise ValueError("Synthetic activation requires the explicitly reviewed replacement")
    manifest, manifest_hash = load_fixture(directory)
    version = manifest["seedVersion"]
    def read(name):
        return json.loads((directory / "raw" / (name + ".json")).read_text(encoding="utf-8"))
    accounts = read("accounts")
    transactions = read("bank-transactions")["transactions"]
    pos = read("pos-sales")["rows"]
    cards = read("held-cards")
    card_transactions = read("held-card-transactions")["transactions"]
    bills = read("held-card-bills")["bills"]
    lines = ["\\set ON_ERROR_STOP on", "BEGIN;", "SET LOCAL standard_conforming_strings = on;",
             "SET LOCAL lock_timeout = '10s';", "SELECT pg_advisory_xact_lock(20260923,4);",
             "DO $import$ DECLARE ds bigint; account_id bigint; src bigint; imp bigint; activated_count int := 0; BEGIN",
             "IF NOT EXISTS (SELECT 1 FROM core.business WHERE business_id=4 AND public_id='biz_01M31BM68YF825MG4GBPA2BDHS') OR NOT EXISTS (SELECT 1 FROM core.store WHERE business_id=4 AND store_id=3 AND public_id='str_01M31BM6EADG0B0VD6YFY3AZHS') THEN RAISE EXCEPTION 'Target identity mismatch'; END IF;",
             "IF EXISTS (SELECT 1 FROM financial.sync_job WHERE business_id=4 AND status IN ('QUEUED','RUNNING')) THEN RAISE EXCEPTION 'Active target jobs; abort'; END IF;",
             "IF EXISTS (SELECT 1 FROM financial.twin_build_job WHERE business_id=4 AND store_id=3 AND status IN ('QUEUED','RUNNING')) THEN RAISE EXCEPTION 'Active target Twin build; abort'; END IF;"]
    if replace_existing:
        lines.extend([
            "IF (SELECT count(*) FROM financial.cash_flow_event WHERE business_id=4 AND store_id=3)<>99 OR (SELECT count(*) FROM financial.pos_daily_sales WHERE business_id=4 AND store_id=3 AND data_source_id=8)<>99 OR (SELECT count(*) FROM financial.source_record WHERE business_id=4 AND store_id=3 AND data_source_id=8)<>99 THEN RAISE EXCEPTION 'Replacement preflight differs from reviewed 99 rows'; END IF;",
            "IF EXISTS (SELECT 1 FROM financial.cash_flow_event e WHERE e.business_id=4 AND e.store_id=3 AND NOT EXISTS (SELECT 1 FROM financial.source_record r WHERE r.source_record_id=e.source_record_id AND r.business_id=4 AND r.store_id=3 AND r.data_source_id=8)) THEN RAISE EXCEPTION 'Unexpected cash source'; END IF;",
            "DELETE FROM financial.cash_flow_event WHERE business_id=4 AND store_id=3;",
            "DELETE FROM financial.pos_daily_sales WHERE business_id=4 AND store_id=3 AND data_source_id=8;",
            "DELETE FROM financial.source_record WHERE business_id=4 AND store_id=3 AND data_source_id=8;",
        ])
    lines.append("IF EXISTS (SELECT 1 FROM financial.cash_flow_event WHERE business_id=4) OR EXISTS (SELECT 1 FROM financial.pos_daily_sales WHERE business_id=4) OR EXISTS (SELECT 1 FROM financial.financial_account WHERE business_id=4) OR EXISTS (SELECT 1 FROM financial.loan_account WHERE business_id=4) OR EXISTS (SELECT 1 FROM financial.held_card_link WHERE business_id=4) THEN RAISE EXCEPTION 'Approved business 4 must be backed up and empty before import'; END IF;")
    def sql(statement):
        lines.append(statement)
    def insert(table, values, returning=None):
        text = "INSERT INTO financial." + table + " (" + ",".join(values) + ") VALUES (" + ",".join(values.values()) + ")"
        sql(text + (" RETURNING " + returning if returning else "") + ";")
    def values(**kwargs):
        return {key: quote(value) for key, value in kwargs.items()}
    def source(kind, ref, observed_end):
        row = values(business_id=4, store_id=3, source_type=kind, connection_status="DISCONNECTED",
                     provider="MOCK", is_mock=True, seed_version=version,
                     public_id=public_id("ds", version + ":4:" + ref), provides_item_level_sales=False,
                     collection_start_at=manifest["period"]["start"] + "T00:00:00+09:00",
                     collection_end_at=observed_end + "T23:59:59+09:00",
                     last_error_code="ADMIN_SEED_IMPORT", last_error_message="합성 자료 직접 적재. REAL 제공자 재수집 대상이 아닙니다.")
        row.update(created_at="now()", updated_at="now()")
        insert("data_source", row, "data_source_id INTO ds")
    def record(kind, external, occurred, account=False, file=False):
        row = values(business_id=4, store_id=3, external_record_id=version + ":" + kind + ":" + external,
                     record_type=kind, occurred_at=occurred, record_status="NORMALIZED" if kind != "POS_SALE" else "RECEIVED")
        row.update(data_source_id="ds", received_at="now()", created_at="now()", updated_at="now()")
        if account:
            row["financial_account_id"] = "account_id"
        if file:
            row["import_file_id"] = "imp"
        insert("source_record", row, "source_record_id INTO src")
    for account in accounts["cashAccounts"]:
        txs = [t for t in transactions if t["externalAccountId"] == account["externalAccountId"]]
        end = max(t["occurredDate"] for t in txs)
        balance = account["openingBalance"] + sum(t["amount"] * (1 if t["direction"] == "IN" else -1) for t in txs)
        assert balance == txs[-1]["balanceAfter"], "Closing balance mismatch"
        source("BANK_ACCOUNT", account["externalAccountId"], end)
        row = values(business_id=4, store_id=3, external_account_id="admin-seed:" + account["externalAccountId"],
                     bank_code=account["bankCode"], bank_name=account["bankName"], account_number_masked="****" + account["accountNumber"][-4:],
                     account_type=account["accountType"], current_balance=balance, is_primary=False,
                     verification_status="UNVERIFIED", account_alias=account["label"], opened_at=account["openedAt"],
                     last_synced_at=end + "T23:59:59+09:00")
        row.update(data_source_id="ds", created_at="now()", updated_at="now()")
        insert("financial_account", row, "financial_account_id INTO account_id")
        if activate_synthetic_accounts:
            # No account_verification rows: this is an explicit fixture assignment,
            # not a claim that the provider's ownership verification ran.
            sql("UPDATE financial.financial_account a SET verification_status='VERIFIED', activated_at=now(), updated_at=now() FROM financial.data_source d WHERE a.financial_account_id=account_id AND a.data_source_id=ds AND a.business_id=4 AND a.store_id=3 AND a.verification_status='UNVERIFIED' AND d.data_source_id=a.data_source_id AND d.business_id=4 AND d.store_id=3 AND d.provider='MOCK' AND d.is_mock=true AND d.seed_version='2.1.20260923' AND d.connection_status='DISCONNECTED';")
            sql("IF NOT FOUND THEN RAISE EXCEPTION 'New synthetic account activation scope mismatch'; END IF; activated_count := activated_count + 1;")
        for tx in txs:
            occurred = tx["occurredDate"] + "T11:30:00+09:00"
            record("BANK_TRANSACTION", tx["sourceRecordId"], occurred, account=True)
            merchant = tx.get("counterpartyName")
            normalized = " ".join(unicodedata.normalize("NFKC", merchant).split()) if merchant else None
            metadata = {"seedVersion": version, "seedCategory": tx["category"], "balanceAfter": tx["balanceAfter"],
                        "provenance": "TEST_FIXTURE", "manifestHash": manifest_hash, "ingestion": "ADMIN_SOURCE_IMPORT"}
            row = values(business_id=4, store_id=3, event_type="BANK_TRANSACTION", direction=tx["direction"], amount=tx["amount"],
                         flow_status="OBSERVED", occurred_at=occurred, category="UNKNOWN", description=tx["description"][:255],
                         source_type="BANK", affects_cash_balance=True, is_excluded=False, is_one_time=False,
                         counterparty_name=merchant, counterparty_name_normalized=normalized, classification_source="UNCLASSIFIED",
                         user_confirmed=False, review_status="NEEDS_REVIEW", public_id=public_id("cfe", version + ":4:" + tx["sourceRecordId"]))
            row.update(source_record_id="src", created_at="now()", updated_at="now()", event_metadata=quote(compact(metadata)) + "::jsonb")
            insert("cash_flow_event", row)
    source("POS", "pos", manifest["period"]["end"])
    raw_pos = directory / "raw" / "pos-sales.json"
    row = values(file_type="POS_SALES", original_file_name="pos-sales.json", storage_location=artifact_uri + "/raw/pos-sales.json",
                 file_hash=hashlib.sha256(raw_pos.read_bytes()).hexdigest(), total_row_count=len(pos), valid_row_count=len(pos), invalid_row_count=0,
                 status="SUCCEEDED", business_id=4, store_id=3, public_id=public_id("imp", version + ":4:pos"),
                 provenance_kind="TEST_FIXTURE", dataset_version=version, manifest_hash=manifest_hash)
    row.update(data_source_id="ds", uploaded_at="now()", completed_at="now()", created_at="now()", updated_at="now()")
    insert("import_file", row, "import_file_id INTO imp")
    for sale in pos:
        record("POS_SALE", sale["sourceRecordId"], sale["salesDate"] + "T00:00:00+09:00", file=True)
        row = values(business_id=4, store_id=3, sales_date=sale["salesDate"], day_of_week=dt.date.fromisoformat(sale["salesDate"]).strftime("%A").upper(),
                     is_business_day=sale["businessDay"], payment_method=sale["paymentMethod"], gross_sales_amount=sale["grossSalesAmount"],
                     cancel_amount=sale["cancelAmount"], refund_amount=sale["refundAmount"], net_sales_amount=sale["netSalesAmount"], order_count=sale["orderCount"])
        row.update(data_source_id="ds", source_record_id="src", created_at="now()", updated_at="now()")
        insert("pos_daily_sales", row)
    source("LOAN", "loan", cards["periodEnd"])
    for loan in accounts["loanAccounts"]:
        row = values(business_id=4, store_id=3, external_loan_id=loan["externalLoanId"], product_name=loan["productName"],
                     outstanding_balance=loan["openingOutstanding"], interest_rate=loan["interestRate"], repayment_amount=loan["repaymentAmount"],
                     repayment_day=loan["repaymentDay"], next_repayment_at=loan["nextRepaymentAt"] + "T00:00:00+09:00",
                     repayment_type=loan["repaymentType"], maturity_at=loan["maturityAt"] + "T00:00:00+09:00", is_current=True,
                     last_synced_at=cards["periodEnd"] + "T23:59:59+09:00")
        row.update(data_source_id="ds", created_at="now()", updated_at="now()")
        insert("loan_account", row)
    for card in cards["cards"]:
        source("HELD_CARD", "card:" + card["cardRef"], cards["periodEnd"])
        token_material = f"HELD_CARD|MOCK|4|{version}:{card['cardRef']}".encode()
        token = base64.urlsafe_b64encode(hmac.new(b"apseogage-public-seed-held-card-v2", token_material, hashlib.sha256).digest()).decode().rstrip("=")
        row = values(business_id=4, provider="MOCK", card_token=token, issuer_name=card["issuerName"], card_name=card["name"],
                     number_masked=card["numberMasked"], withdrawal_weekday=card["withdrawalWeekday"], provenance="TEST_FIXTURE",
                     dataset_version=version, manifest_hash=manifest_hash, coverage_status="UNKNOWN", requested_from=cards["periodStart"], requested_to=cards["periodEnd"])
        row["data_source_id"] = "ds"
        insert("held_card_link", row)
        for tx in (t for t in card_transactions if t["cardRef"] == card["cardRef"]):
            projection = {key: tx[key] for key in ["providerTransactionId", "categoryId", "categoryName", "merchantId", "merchantName", "date", "time", "amount", "status", "billed", "paymentStatus"]}
            record("HELD_CARD_TRANSACTION", tx["sourceRecordId"], tx["date"] + "T" + tx["time"] + "+09:00")
            encoded = compact(projection)
            row = values(provider_transaction_id=tx["providerTransactionId"], transaction_date=tx["date"], transaction_time=tx["time"], amount=tx["amount"], projection_hash=hashlib.sha256(encoded.encode()).hexdigest())
            row.update(data_source_id="ds", source_record_id="src", projection=quote(encoded) + "::jsonb")
            insert("held_card_transaction", row)
        for bill in (b for b in bills if b["cardRef"] == card["cardRef"]):
            projection = {key: bill.get(key) for key in ["month", "week", "billingDate", "totalAmount", "status", "paymentDate", "paymentTime"]}
            record("HELD_CARD_BILL", bill["sourceRecordId"], bill["billingDate"] + "T00:00:00+09:00")
            encoded = compact(projection)
            row = values(billing_month=bill["month"], billing_week=bill["week"], total_amount=bill["totalAmount"], projection_hash=hashlib.sha256(encoded.encode()).hexdigest())
            row.update(data_source_id="ds", source_record_id="src", projection=quote(encoded) + "::jsonb")
            insert("held_card_bill", row)
    if activate_synthetic_accounts:
        sql("IF activated_count<>2 THEN RAISE EXCEPTION 'Expected exactly two synthetic account assignments'; END IF;")
    audit = {"seedVersion": version, "manifestHash": manifest_hash, "retainedArtifact": artifact_uri,
             "syntheticFixtureNotExternalOwnership": True, "syntheticAccountsActivated": activate_synthetic_accounts,
             "bankEvents": len(transactions), "posRows": len(pos), "cards": len(cards["cards"]),
             "cardTransactions": len(card_transactions), "cardBills": len(bills), "loans": len(accounts["loanAccounts"]),
             "heldCardBaselineRevisionsCreated": False, "analysisGeneratedByImport": False,
             "storePublicId": STORE_PUBLIC}
    sql("INSERT INTO core.audit_log(action,target_type,target_id,before_data,after_data,created_at,business_id,user_id) VALUES ('ADMIN_TEST_FIXTURE_REPLACE','STORE','3'," +
        quote(compact({"replacedSourceId": 8, "bankOrPosCashRows": 99, "posRows": 99, "sourceRows": 99} if replace_existing else {})) + "::jsonb," +
        quote(compact(audit)) + "::jsonb,now(),4,3);")
    sql("END $import$;")
    sql("ROLLBACK;" if dry_run else "COMMIT;")
    return "\n".join(lines) + "\n", {"businessId": 4, "storeId": 3, "storePublicId": STORE_PUBLIC, "seedVersion": version,
        "manifestHash": manifest_hash, "bankEvents": len(transactions), "posRows": len(pos), "cards": len(cards["cards"]),
        "cardTransactions": len(card_transactions), "cardBills": len(bills), "loans": len(accounts["loanAccounts"]),
        "accountsVerified": activate_synthetic_accounts, "syntheticFixtureNotExternalOwnership": True,
        "heldCardBaselineRevisionsCreated": False, "sourceConnectionStatus": "DISCONNECTED"}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--fixture", type=Path, required=True)
    parser.add_argument("--business-id", type=int, required=True, choices=[BUSINESS])
    parser.add_argument("--store-id", type=int, required=True, choices=[STORE])
    parser.add_argument("--store-public-id", required=True, choices=[STORE_PUBLIC])
    parser.add_argument("--artifact-uri", required=True, help="Actual retained seed folder path/URI on target host")
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--replace-existing", action="store_true", help="Replace only the reviewed 99 rows after operator backup")
    parser.add_argument("--dry-run", action="store_true", help="End generated SQL with ROLLBACK")
    parser.add_argument("--activate-synthetic-accounts", action="store_true", help="Audit explicit assignment of ONLY these two synthetic accounts; never create external ownership evidence")
    args = parser.parse_args()
    if args.output.exists():
        parser.error("Refusing to overwrite output")
    sql, summary = generate(args.fixture.resolve(), args.artifact_uri.rstrip("/"), args.replace_existing, args.dry_run, args.activate_synthetic_accounts)
    args.output.write_text(sql, encoding="utf-8", newline="\n")
    print(json.dumps(summary, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
