#!/usr/bin/env node
/**
 * 복제 정합 검사 (OQ-015).
 *
 * simulation-service 와 financial-service 는 Tool Gateway 기계와 AI 교차검증 기계를
 * **복제**해서 갖는다. ArchUnit 이 크로스 서비스 import 를 막고 공유 라이브러리 모듈이
 * 없어 그렇게 했다 (PublicId·ErrorCode·BusinessException 도 같은 관례를 따른다).
 *
 * 복제의 유일한 위험은 **한쪽만 고치는 것**이다. 이 스크립트는 두 디렉터리의 파일을
 * 텍스트로 읽어, package 선언만 다르고 나머지는 같은지 확인한다.
 *
 * 검사 그룹이 셋이다.
 *
 *   - ai/toolgateway : 양쪽 파일 목록이 같아야 한다 (mirror)
 *   - ai/summary     : 한쪽에만 있는 파일이 정상이다 (intersect). financial 은 진단
 *                      요약 화면·조회까지 갖고 simulation 은 챗봇용 검증 기계만 갖는다.
 *   - common         : 적어 둔 파일만 비교한다 (only). PublicId 는 Auth·Gateway·Notification 도
 *                      비교해 다섯 서비스의 레지스트리를 지킨다. error/·config/ 는 서비스별로
 *                      갈라져 있고 그건 정상이다 — 그룹 주석 참조.
 *
 * Gradle 모듈이 분리돼 있어 테스트 코드에서는 이 비교를 할 수 없다 — 그래서 스크립트다.
 * 각 서비스 안의 계약값 자체는 ToolGatewayContractTest 가 리터럴로 잠근다.
 *
 *   node docs/reviews/tools/validate-ai-contract-parity.cjs
 *
 * exit 0 = 일치 / exit 1 = 어긋남
 */
'use strict';

const fs = require('fs');
const path = require('path');

const ROOT = path.resolve(__dirname, '..', '..', '..');

const LEFT_SERVICE = 'simulation-service';
const LEFT_PKG = 'com.ssafy.apseogage.simulation';
const LEFT_BASE = path.join(
  ROOT, 'backend/simulation-service/src/main/java/com/ssafy/apseogage/simulation');

const RIGHT_SERVICE = 'financial-service';
const RIGHT_PKG = 'com.ssafy.apseogage.financial';
const RIGHT_BASE = path.join(
  ROOT, 'backend/financial-service/src/main/java/com/ssafy/apseogage/financial');

/**
 * 검사 그룹.
 *
 * mode 'mirror'    — 양쪽 파일 목록이 같아야 한다. 한쪽에만 있으면 복제 누락이다.
 * mode 'intersect' — 한쪽에만 있는 파일이 정상이다. 양쪽에 다 있는 것만 비교하고,
 *                    required 에 적은 파일은 양쪽에 반드시 있어야 한다.
 */
const GROUPS = [
  {
    name: 'ai/toolgateway',
    rel: 'ai/toolgateway',
    mode: 'mirror',
    // ToolCode 는 그 서비스가 허용하는 Tool 목록 = Allowlist 자체다. 같을 수가 없다.
    // infrastructure/** 는 각자의 스키마·계약을 읽는 구현이다.
    divergent: ['domain/ToolCode.java', /^infrastructure\//],
    required: ['domain/ToolCode.java'],
    requiredPrefix: ['infrastructure/'],
  },
  {
    name: 'ai/summary',
    rel: 'ai/summary',
    mode: 'intersect',
    // financial 만 화면(presentation)과 조회·LLM 호출(infrastructure)을 갖는다.
    divergent: [/^infrastructure\//, /^presentation\//],
    // 교차검증의 핵심이다. 한쪽만 고치면 같은 문장이 한쪽에서만 폐기된다 —
    // 챗봇과 진단 요약이 같은 숫자를 다르게 판정하게 된다 (FR-AI-010).
    required: [
      'application/FigureExtractor.java',
      'application/SummaryVerifier.java',
      'application/VerificationResult.java',
      'application/SummaryGenerator.java',
      'application/SummaryGenerationException.java',
      'domain/ExtractedDate.java',
      'domain/ExtractedFigure.java',
      'domain/GeneratedSummary.java',
      'domain/MetricUnit.java',
      'domain/SafeContext.java',
      'domain/SummaryMetric.java',
      'domain/SummaryStatus.java',
      'domain/SummaryTimepoint.java',
    ],
    requiredPrefix: [],
  },
  {
    name: 'common',
    rel: 'common',
    // only 모드: 여기 적은 파일만 비교한다.
    //
    // 왜 `common/**` 전체가 아닌가. error/ 와 config/ 는 서비스별로 갈라져 있다 —
    // financial 은 DUPLICATE_IMPORT, simulation 은 IDEMPOTENCY_KEY_CONFLICT 를 갖고
    // 스케줄러 설정도 필요한 빈이 다르다. 그건 각 서비스의 도메인이므로 바이트
    // 일치를 요구하면 서로의 코드를 계속 복사해야 한다.
    //
    // 남은 위험: 같은 이름의 ErrorCode 가 서비스마다 다른 HTTP status 를 갖는 경우는
    // 이 검사가 잡지 못한다. 그건 바이트 비교가 아니라 값 비교가 필요하다 (미구현).
    mode: 'only',
    divergent: [],
    // /internal 문맥 해석이 어긋나면 한쪽만 인증을 통과시킨다 (OQ-013).
    // 경로·ID 규약이 갈라지면 같은 자원이 서비스마다 다른 주소를 갖는다.
    only: [
      'api/ApiPaths.java',
      'api/PublicId.java',
      'error/ErrorResponse.java',
      'event/EventEnvelope.java',
      'event/Topics.java',
      'web/InternalContext.java',
      'web/InternalContextResolver.java',
      'web/RequestIdFilter.java',
      'web/WebConfig.java',
    ],
    required: [],
    requiredPrefix: [],
  },
];

function isDivergent(group, rel) {
  return group.divergent.some((d) => (typeof d === 'string' ? d === rel : d.test(rel)));
}

function listJava(dir) {
  const out = [];
  (function walk(cur) {
    for (const entry of fs.readdirSync(cur, { withFileTypes: true })) {
      const full = path.join(cur, entry.name);
      if (entry.isDirectory()) walk(full);
      else if (entry.name.endsWith('.java')) {
        out.push(path.relative(dir, full).split(path.sep).join('/'));
      }
    }
  })(dir);
  return out.sort();
}

/** package 만 상대 서비스 것으로 바꿔서 비교한다. 줄바꿈 차이는 무시한다. */
function normalize(source, sourcePackage = LEFT_PKG) {
  return source
    .split(sourcePackage).join(RIGHT_PKG)
    .replace(/\r\n/g, '\n')
    .replace(/\s+$/, '');
}

const problems = [];
let compared = 0;
const divergentByDesign = [];

for (const group of GROUPS) {
  const leftDir = path.join(LEFT_BASE, group.rel);
  const rightDir = path.join(RIGHT_BASE, group.rel);

  for (const pair of [[LEFT_SERVICE, leftDir], [RIGHT_SERVICE, rightDir]]) {
    if (!fs.existsSync(pair[1])) {
      problems.push(`${group.name} — ${pair[0]} 에 디렉터리가 없다: ${pair[1]}`);
    }
  }
  if (!fs.existsSync(leftDir) || !fs.existsSync(rightDir)) continue;

  const leftAll = listJava(leftDir);
  const rightAll = listJava(rightDir);

  for (const f of leftAll.filter((x) => isDivergent(group, x))) {
    divergentByDesign.push(`${LEFT_SERVICE}:${group.name}/${f}`);
  }
  for (const f of rightAll.filter((x) => isDivergent(group, x))) {
    divergentByDesign.push(`${RIGHT_SERVICE}:${group.name}/${f}`);
  }

  const inScope = (f) => !isDivergent(group, f)
    && (group.mode !== 'only' || group.only.includes(f));

  const left = leftAll.filter(inScope);
  const right = rightAll.filter(inScope);

  // only 모드는 목록에 적은 파일이 양쪽에 다 있어야 한다.
  if (group.mode === 'only') {
    for (const f of group.only) {
      if (!leftAll.includes(f)) {
        problems.push(`${group.name}/${f} — ${LEFT_SERVICE} 에 없다 (비교 목록에 있다)`);
      }
      if (!rightAll.includes(f)) {
        problems.push(`${group.name}/${f} — ${RIGHT_SERVICE} 에 없다 (비교 목록에 있다)`);
      }
    }
  }

  // 1) 파일 존재.
  //    mirror 는 목록이 같아야 하고, intersect 는 required 만 확인한다.
  if (group.mode === 'mirror') {
    for (const f of left) {
      if (!right.includes(f)) {
        problems.push(
          `${group.name}/${f} — ${LEFT_SERVICE} 에만 있다. ${RIGHT_SERVICE} 에 복제되지 않았다`);
      }
    }
    for (const f of right) {
      if (!left.includes(f)) {
        problems.push(
          `${group.name}/${f} — ${RIGHT_SERVICE} 에만 있다. ${LEFT_SERVICE} 에 반영되지 않았다`);
      }
    }
  }

  for (const f of group.required) {
    if (!leftAll.includes(f)) {
      problems.push(`${group.name}/${f} — ${LEFT_SERVICE} 에 없다 (양쪽에 반드시 있어야 한다)`);
    }
    if (!rightAll.includes(f)) {
      problems.push(`${group.name}/${f} — ${RIGHT_SERVICE} 에 없다 (양쪽에 반드시 있어야 한다)`);
    }
  }
  for (const prefix of group.requiredPrefix) {
    for (const pair of [[LEFT_SERVICE, leftAll], [RIGHT_SERVICE, rightAll]]) {
      if (!pair[1].some((f) => f.startsWith(prefix))) {
        problems.push(`${group.name} — ${pair[0]} 에 ${prefix} 구현이 없다`);
      }
    }
  }

  // 2) 양쪽에 있는 파일의 내용 — package 를 맞춘 뒤 같아야 한다.
  for (const f of left) {
    if (!right.includes(f)) continue;
    compared += 1;

    const l = normalize(fs.readFileSync(path.join(leftDir, f), 'utf8'));
    const r = normalize(fs.readFileSync(path.join(rightDir, f), 'utf8'));

    if (l !== r) {
      const ll = l.split('\n');
      const rl = r.split('\n');
      const at = ll.findIndex((line, i) => line !== rl[i]);
      problems.push(
        `${group.name}/${f} — 내용이 다르다 (${at + 1}번째 줄)\n`
        + `      ${LEFT_SERVICE}: ${JSON.stringify((ll[at] || '(줄 없음)').trim())}\n`
        + `      ${RIGHT_SERVICE}: ${JSON.stringify((rl[at] || '(줄 없음)').trim())}`);
    }
  }
}

// PublicId 는 다섯 서비스의 공통 레지스트리다. AI 전용 코드의 비교 범위는 넓히지 않는다.
// Simulation ↔ Financial 은 위 common 그룹이 검사하고, 나머지 세 복제본을 추가로 검사한다.
const publicIdPath = path.join(LEFT_BASE, 'common/api/PublicId.java');
if (fs.existsSync(publicIdPath)) {
  const reference = normalize(fs.readFileSync(publicIdPath, 'utf8'));
  for (const [service, packageName] of [
    ['auth-service', 'auth'],
    ['gateway-api', 'gateway'],
    ['notification-service', 'notification'],
  ]) {
    const file = path.join(ROOT, 'backend', service,
      'src/main/java/com/ssafy/apseogage', packageName, 'common/api/PublicId.java');
    if (!fs.existsSync(file)) {
      problems.push(`common/api/PublicId.java — ${service} 에 없다 (다섯 서비스 필수 복제본)`);
      continue;
    }
    compared += 1;
    const replica = normalize(fs.readFileSync(file, 'utf8'), `com.ssafy.apseogage.${packageName}`);
    if (reference !== replica) {
      const expected = reference.split('\n');
      const actual = replica.split('\n');
      const at = expected.findIndex((line, i) => line !== actual[i]);
      problems.push(`common/api/PublicId.java — ${service} 내용이 다르다 (${at + 1}번째 줄)\n`
        + `      ${LEFT_SERVICE}: ${JSON.stringify((expected[at] || '(줄 없음)').trim())}\n`
        + `      ${service}: ${JSON.stringify((actual[at] || '(줄 없음)').trim())}`);
    }
  }
}

if (problems.length > 0) {
  console.error(`FAIL  복제가 어긋났다 (${problems.length}건)`);
  console.error('');
  for (const p of problems) console.error(`  - ${p}`);
  console.error('');
  console.error('한쪽만 고쳤다. 양쪽을 같게 맞추거나,'
    + ' 의도한 분기라면 이 스크립트의 GROUPS[].divergent 에 추가한다.');
  process.exit(1);
}

console.log(`PASS  기계 파일 ${compared}개가 일치한다 (package 선언만 다르다).`);
console.log(`      검사 그룹: ${GROUPS.map((g) => g.name).join(', ')}`);
console.log('      PublicId: Simulation·Financial·Auth·Gateway·Notification 5개 서비스');
console.log(`      서비스별로 다른 것이 정상인 파일 ${divergentByDesign.length}개:`);
for (const f of divergentByDesign) console.log(`        ${f}`);
