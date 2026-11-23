import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createHash } from 'node:crypto';
import { generatePosFixture } from './pos-fixture.mjs';

const input = { asOfDate: '2026-09-18', version: 'pos-v1', seed: 42 };
test('deterministic public POS CSV covers twelve complete months and elapsed current dates', () => {
  const first = generatePosFixture(input);
  assert.deepEqual(first, generatePosFixture(input));
  const [header, ...lines] = first.csv.trim().split('\n');
  assert.equal(header, '영업일자,결제수단,총매출금액,취소금액,환불금액,순매출금액,주문건수,영업여부');
  const rows = lines.map(line => line.split(','));
  assert.equal(rows[0][0], '2025-09-01');
  assert.equal(rows.at(-1)[0], '2026-09-18');
  assert.ok(rows.every(row => row[0] <= input.asOfDate));
  assert.equal(new Set(rows.filter(row => row[0] < '2026-09-01').map(row => row[0].slice(0,7))).size, 12);
  assert.equal(new Set(rows.map(row => `${row[0]}:${row[1]}`)).size, rows.length);
  assert.ok(rows.every(row => Number(row[2]) - Number(row[3]) - Number(row[4]) === Number(row[5])));
  assert.equal(first.manifest.csvSha256, createHash('sha256').update(first.csv).digest('hex'));
  assert.equal(first.manifest.kind, 'TEST_FIXTURE');
  assert.equal(first.manifest.timezone, 'Asia/Seoul');
  assert.equal(first.manifest.rows[0].id, 'pos-v1:2025-09-01:CARD');
});
test('leap day and timezone changes do not change calendar output', () => {
  const leap = { ...input, asOfDate: '2024-03-01' };
  const before = generatePosFixture(leap);
  const previous = process.env.TZ;
  try { process.env.TZ = 'America/Los_Angeles'; assert.deepEqual(generatePosFixture(leap), before); }
  finally { if (previous === undefined) delete process.env.TZ; else process.env.TZ = previous; }
  assert.match(before.csv, /2024-02-29,CARD,/);
});
test('invalid calendar, seed and version are rejected', () => {
  for (const override of [{ asOfDate: '2026-02-30' }, { version: '' }, { seed: NaN }, { seed: 1.5 }]) {
    assert.throws(() => generatePosFixture({ ...input, ...override }));
  }
  assert.notEqual(generatePosFixture(input).csv, generatePosFixture({ ...input, seed: 43 }).csv);
});
