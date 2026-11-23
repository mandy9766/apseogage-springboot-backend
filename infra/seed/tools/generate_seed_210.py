"""Generate immutable cafe Seed 2.1.0; --verify performs no writes."""
import argparse
import hashlib
import json
from pathlib import Path
from cafe_seed_210 import build_ledger

ROOT = Path(__file__).resolve().parents[3]
TARGET = ROOT / 'infra/seed/2.1.0'


def encoded(value):
    return (json.dumps(value, ensure_ascii=False, indent=2) + '\n').encode('utf-8')


def build():
    files = {name: encoded(value) for name, value in build_ledger().items()}
    files['golden/hand-check.md'] = (ROOT / 'infra/seed/hand-check/2.1.0.md').read_bytes()
    manifest = dict(seedVersion='2.1.0', inputSchemaVersion=2, generatorRuleVersion='2.1.0',
        generatedBy='infra/seed/tools/generate_seed_210.py',
        period={'start':'2024-09-01','end':'2026-08-31'}, timeZone='Asia/Seoul',
        baseMonth='2026-09', planningBaseDate='2026-09-01', planningMonthlyEnd='2027-08-31',
        storeCode='CAFE-SEED-021', disclaimer='전부 합성 카페 테스트 데이터. 실금융망 이력과 혼합 금지.',
        requiredInputs=[name for name in files if name.startswith('raw/') or name == 'calendar.json'],
        files=[dict(path=name, scope='GOLDEN' if name.startswith('golden/') else 'INPUT',
            sha256=hashlib.sha256(content).hexdigest(), bytes=len(content))
            for name, content in sorted(files.items())])
    files['manifest.json'] = encoded(manifest)
    return files


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--verify', action='store_true')
    args = parser.parse_args()
    files = build()
    existing = {p.relative_to(TARGET).as_posix() for p in TARGET.rglob('*') if p.is_file()} if TARGET.exists() else set()
    if args.verify:
        if existing != set(files) or any((TARGET/name).read_bytes() != content for name, content in files.items()):
            raise SystemExit('Seed 2.1.0 verification failed')
    else:
        if existing - set(files):
            raise SystemExit('Unexpected 2.1.0 files; refusing to overwrite')
        for name, content in files.items():
            path = TARGET / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(content)
    print(f'Seed 2.1.0: {len(files)} files '+('verified' if args.verify else 'generated'))


if __name__ == '__main__':
    main()
