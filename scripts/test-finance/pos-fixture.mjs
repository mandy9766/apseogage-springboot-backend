import { createHash } from 'node:crypto';
import { mkdir, writeFile } from 'node:fs/promises';
import { resolve, join } from 'node:path';
import { pathToFileURL } from 'node:url';

const HEADER = '영업일자,결제수단,총매출금액,취소금액,환불금액,순매출금액,주문건수,영업여부';
const iso = date => date.toISOString().slice(0, 10);
const digest = text => createHash('sha256').update(text).digest('hex');

/** Pure deterministic test-data generator; ISO input is a Seoul calendar date, never an instant. */
export function generatePosFixture({ asOfDate, version, seed }) {
  if (typeof asOfDate !== 'string' || !/^\d{4}-\d{2}-\d{2}$/.test(asOfDate)) throw new Error('ISO asOfDate required');
  const end = new Date(`${asOfDate}T00:00:00Z`);
  if (!Number.isFinite(end.valueOf()) || iso(end) !== asOfDate) throw new Error('Invalid calendar date');
  if (typeof version !== 'string' || !/^[A-Za-z0-9_.-]{1,100}$/.test(version)) throw new Error('Stable dataset version required');
  if (!Number.isSafeInteger(seed)) throw new Error('Integer seed required');
  const start = new Date(Date.UTC(end.getUTCFullYear() - 1, end.getUTCMonth(), 1));
  const lines = [HEADER], rows = [];
  for (let day = new Date(start); day <= end; day.setUTCDate(day.getUTCDate() + 1)) {
    const date = iso(day), open = day.getUTCDay() !== 1;
    for (const channel of ['CARD', 'CASH']) {
      const noise = Number.parseInt(digest(`${seed}:${version}:${date}:${channel}`).slice(0, 8), 16) % 41;
      const orders = open ? (channel === 'CARD' ? 40 : 10) + noise : 0;
      const gross = orders * (4500 + day.getUTCMonth() * 50);
      const cancel = open && noise % 11 === 0 ? 4500 : 0;
      const refund = open && noise % 17 === 0 ? 4500 : 0;
      lines.push([date, channel, gross, cancel, refund, gross - cancel - refund, orders, open ? 'Y' : 'N'].join(','));
      rows.push({ id: `${version}:${date}:${channel}`, date, channel });
    }
  }
  const csv = `${lines.join('\n')}\n`;
  const manifest = { schemaVersion: 1, kind: 'TEST_FIXTURE', datasetVersion: version, asOfDate,
    timezone: 'Asia/Seoul', seed, range: { from: iso(start), through: asOfDate }, csvSha256: digest(csv), rows };
  return { csv, manifest };
}

if (process.argv[1] && import.meta.url === pathToFileURL(resolve(process.argv[1])).href) {
  try {
    const args = process.argv.slice(2), options = {};
    for (let i = 0; i < args.length; i += 2) {
      if (!['--as-of-date', '--version', '--seed', '--output-dir'].includes(args[i]) || !args[i + 1]) throw new Error('Expected --as-of-date, --version, --seed and optional --output-dir');
      if (options[args[i]]) throw new Error('Duplicate argument');
      options[args[i]] = args[i + 1];
    }
    const generated = generatePosFixture({ asOfDate: options['--as-of-date'], version: options['--version'], seed: Number(options['--seed']) });
    const manifestText = `${JSON.stringify(generated.manifest, null, 2)}\n`;
    const manifestHash = digest(manifestText);
    if (options['--output-dir']) {
      const dir = resolve(options['--output-dir']);
      await mkdir(dir, { recursive: true });
      await writeFile(join(dir, 'pos-fixture.csv'), generated.csv, { flag: 'wx' });
      await writeFile(join(dir, 'pos-fixture.manifest.json'), manifestText, { flag: 'wx' });
    }
    console.log(JSON.stringify({ ...generated.manifest, rows: generated.manifest.rows.length, manifestHash,
      provenance: { kind: 'TEST_FIXTURE', datasetVersion: generated.manifest.datasetVersion, manifestHash } }, null, 2));
  } catch (error) { console.error(error.message); process.exitCode = 1; }
}
