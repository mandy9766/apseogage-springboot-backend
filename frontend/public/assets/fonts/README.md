# Prototype fonts

Unmodified WOFF2 files extracted from the user-supplied `앞서가게 프로토타입 v7 (오프라인).html`.

- This is the single font asset directory used by the migrated prototype and dashboard features.
- `OFL.txt` contains the copyright notices and SIL Open Font License 1.1.
- Original license sources: [Pretendard](https://github.com/orioncactus/pretendard/blob/main/LICENSE), [Gowun Batang](https://github.com/google/fonts/blob/main/ofl/gowunbatang/OFL.txt).
- Reproduce or verify the assets with `node scripts/migrate-prototype-v7.mjs <absolute-prototype-html> [--verify]` from `frontend`. The script parses bundled data only; it does not execute or serve the prototype runtime.
- Fonts are served locally and no font CDN request is required. The browser loads only relevant Unicode subsets.
