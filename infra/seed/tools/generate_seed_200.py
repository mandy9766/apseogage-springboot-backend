"""Generate immutable cafe Seed 2.0.0; --verify never writes. Legacy versions are untouched."""
import argparse
import hashlib
import json
import csv
import io
from pathlib import Path
from cafe_seed_200 import build_ledger

ROOT = Path(__file__).resolve().parents[3]
TARGET = ROOT / 'infra/seed/2.0.0'


def encoded(value):
    return (json.dumps(value, ensure_ascii=False, indent=2)+'\n').encode('utf-8')


def build():
    files = {name:encoded(value) for name,value in build_ledger().items()}
    files['golden/hand-check.md'] = (ROOT/'infra/seed/hand-check/2.0.0.md').read_bytes()
    manifest = dict(seedVersion='2.0.0', inputSchemaVersion=2, generatorRuleVersion='2.0.0',
                    generatedBy='infra/seed/tools/generate_seed_200.py',
                    period={'start':'2024-09-01','end':'2026-08-31'}, timeZone='Asia/Seoul',
                    baseMonth='2026-09', planningBaseDate='2026-09-01', planningMonthlyEnd='2027-08-31',
                    storeCode='CAFE-SEED-02', disclaimer='전부 합성 카페 테스트 데이터. 실금융망 이력과 혼합 금지.',
                    requiredInputs=[n for n in files if n.startswith('raw/') or n=='calendar.json'],
                    files=[dict(path=n,scope='GOLDEN' if n.startswith('golden/') else 'INPUT',
                                sha256=hashlib.sha256(b).hexdigest(),bytes=len(b)) for n,b in sorted(files.items())])
    files['manifest.json'] = encoded(manifest)
    return files


def pos_csv(files):
    """POS_STANDARD import projection, not a second synthetic sales generator."""
    output = io.StringIO(newline='')
    writer = csv.writer(output, lineterminator='\n')
    writer.writerow(['영업일자', '결제수단', '총매출금액', '취소금액', '환불금액', '순매출금액', '주문건수', '영업여부'])
    for row in json.loads(files['raw/pos-sales.json'])['rows']:
        writer.writerow([row['salesDate'], row['paymentMethod'], row['grossSalesAmount'], row['cancelAmount'],
                         row['refundAmount'], row['netSalesAmount'], row['orderCount'], 'Y' if row['businessDay'] else 'N'])
    return output.getvalue()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--verify', action='store_true')
    parser.add_argument('--export-pos', type=Path, help='Write a new POS_STANDARD CSV; never overwrite an existing file')
    args = parser.parse_args()
    files = build()
    if args.export_pos:
        if args.verify:
            parser.error('--verify is read-only; use --export-pos separately')
        with args.export_pos.open('x', encoding='utf-8-sig', newline='') as output:
            output.write(pos_csv(files))
        print('POS_STANDARD CSV exported (TEST_FIXTURE 2.0.0; set provenance when importing)')
        return
    existing = {p.relative_to(TARGET).as_posix() for p in TARGET.rglob('*') if p.is_file()}
    if args.verify:
        if existing != set(files) or any((TARGET/n).read_bytes()!=b for n,b in files.items()):
            raise SystemExit('Seed 2.0.0 verification failed')
    else:
        if existing-set(files):
            raise SystemExit('Unexpected files; refusing to overwrite')
        for n,b in files.items():
            path = TARGET/n
            path.parent.mkdir(parents=True,exist_ok=True)
            path.write_bytes(b)
    print(f'Seed 2.0.0: {len(files)} files '+('verified' if args.verify else 'generated'))


if __name__ == '__main__':
    main()
