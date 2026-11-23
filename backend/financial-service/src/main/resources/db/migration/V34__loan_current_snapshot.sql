-- BE-006: retain historical loan rows, but publish only the latest successful whole list.
ALTER TABLE financial.data_source ADD COLUMN loan_snapshot_fetched_at TIMESTAMPTZ NULL;
ALTER TABLE financial.loan_account ADD COLUMN is_current BOOLEAN NOT NULL DEFAULT true;

-- Do not allow an older response to replace pre-upgrade observations.
UPDATE financial.data_source d
   SET loan_snapshot_fetched_at = l.latest
  FROM (SELECT data_source_id, MAX(last_synced_at) AS latest
          FROM financial.loan_account GROUP BY data_source_id) l
 WHERE d.data_source_id = l.data_source_id;

COMMENT ON COLUMN financial.data_source.loan_snapshot_fetched_at IS
    'Latest accepted complete loan-list query start time, including empty lists; monotonic publication fence';
COMMENT ON COLUMN financial.loan_account.is_current IS
    'Present in latest successful whole loan list; false retains history but excludes current debt totals';
