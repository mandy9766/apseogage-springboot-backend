// Run: node docs/reviews/tools/validate-work-items.cjs
// Reads the v1.5 documents and writes only ../evidence/work-items-results.json.
const fs = require('node:fs');
const path = require('node:path');

const root = path.resolve(__dirname, '../../..');
const outputPath = path.resolve(__dirname, '../evidence/work-items-results.json');
const read = (file) => fs.readFileSync(path.join(root, file), 'utf8').replace(/\r\n/g, '\n');
const workId = /(?:BE|FE|AI|INF|QA)-\d{3}/g;
const requirementId = /(?:FR-[A-Z]+|BR|NFR)-\d{3}/g;
const ownerName = (name) => name.trim().replace(/ 팀장$/, '');
const duplicates = (values) => [...new Set(values.filter((value, i) => values.indexOf(value) !== i))].sort();
const difference = (left, right) => [...new Set(left)].filter((value) => !new Set(right).has(value)).sort();
const fieldsOf = (body) => Object.fromEntries([...body.matchAll(/^\| ([^|]+?) \| ([^|]+?) \|$/gm)].map((m) => [m[1], m[2]]));
const document = read('docs/요구사항 정의서.md');
const tasks = [...document.matchAll(/<summary><strong>((?:BE|FE|AI|INF|QA)-\d{3}) · (.*?)<\/strong>.*?<\/summary>(.*?)<\/details>/gs)].map((match) => {
  const fields = fieldsOf(match[3]);
  const [sprint, part] = fields['Sprint / Part'].split(' / ');
  return {
    id: match[1], title: match[2], line: document.slice(0, match.index).split('\n').length,
    owner: fields['담당자 / 상태'].split(' / ')[0], sprint, part,
    storyPoints: Number(fields['우선순위 / Story Point'].split(' / ')[1]),
    prerequisites: fields['선행 작업'].match(workId) || [],
    requirementIds: fields['관련 요구사항'].match(requirementId) || [],
  };
});
const taskMap = new Map(tasks.map((task) => [task.id, task]));
const errors = [];
const check = (name, actual, expected) => {
  if (actual !== expected) errors.push({ check: name, actual, expected });
};
const unknownPrerequisites = tasks.flatMap((task) => task.prerequisites.filter((id) => !taskMap.has(id)).map((id) => ({ taskId: task.id, prerequisite: id })));
const laterSprintPrerequisites = tasks.flatMap((task) => task.prerequisites.filter((id) => taskMap.has(id) && Number(taskMap.get(id).sprint.split(' ')[1]) > Number(task.sprint.split(' ')[1])).map((id) => ({ taskId: task.id, prerequisite: id })));
const visited = new Set();
const visiting = [];
const cycles = [];
function visit(id) {
  if (visiting.includes(id)) { cycles.push([...visiting.slice(visiting.indexOf(id)), id]); return; }
  if (visited.has(id) || !taskMap.has(id)) return;
  visiting.push(id);
  taskMap.get(id).prerequisites.forEach(visit);
  visiting.pop();
  visited.add(id);
}
tasks.forEach((task) => visit(task.id));
function totalsFor(field) {
  const totals = {};
  for (const task of tasks) {
    const total = totals[task[field]] ||= { count: 0, storyPoints: 0 };
    total.count++;
    total.storyPoints += task.storyPoints;
  }
  return totals;
}
const bySprint = totalsFor('sprint');
const byOwner = totalsFor('owner');
const byPart = totalsFor('part');
const summaryMismatches = [];
for (const [heading, end, actual] of [['### Sprint별', '### 담당자별', bySprint], ['### 담당자별', '### Part별', byOwner], ['### Part별', '## 15.3', byPart]]) {
  const section = document.split(heading)[1].split(end)[0];
  const declared = [...section.matchAll(/^\| ([^|]+) \| (\d+) \| (\d+) \|$/gm)];
  for (const row of declared) {
    if (actual[row[1]]?.count !== Number(row[2]) || actual[row[1]]?.storyPoints !== Number(row[3])) summaryMismatches.push({ section: heading, label: row[1], declaredCount: Number(row[2]), declaredStoryPoints: Number(row[3]), actual: actual[row[1]] });
  }
  check(`${heading} summary rows`, declared.length, Object.keys(actual).length);
}

const requirementIds = fs.readdirSync(path.join(root, 'docs/requirements')).filter((file) => file.endsWith('.md')).flatMap((file) => [...read(`docs/requirements/${file}`).matchAll(/^\| ((?:FR-[A-Z]+|BR|NFR)-\d{3}) \|/gm)].map((m) => m[1]));
const referencedRequirements = [...new Set(tasks.flatMap((task) => task.requirementIds))].sort();
const assignment = read('docs/API_WORK_ASSIGNMENT.md');
const implementationAssignments = assignment.split('## 2. 구현 담당')[1].split('## 3.')[0].split('\n').filter((line) => line.startsWith('|')).flatMap((line) => (line.match(workId) || []).map((id) => ({ id, owner: ownerName(line.split('|')[1]) })));
const implementationOwnerMismatches = implementationAssignments.filter((row) => taskMap.has(row.id) && taskMap.get(row.id).owner !== row.owner).map((row) => ({ ...row, taskOwner: taskMap.get(row.id).owner }));

const apis = fs.readdirSync(path.join(root, 'docs/api-spec/endpoints')).filter((file) => file.endsWith('.md')).flatMap((file) => [...read(`docs/api-spec/endpoints/${file}`).matchAll(/^\| `([A-Z]+-\d{2})` \|.*?\| `(REVIEW|READY|DEPRECATED)` \| (.*?) \|$/gm)].map((m) => ({ id: m[1], status: m[2], owner: ownerName(m[3]), file })));
const activeApis = apis.filter((api) => api.status !== 'DEPRECATED');
const deprecatedApis = apis.filter((api) => api.status === 'DEPRECATED');
const apiAssignments = assignment.split('## 2. 구현 담당')[0].split('\n').filter((line) => line.startsWith('|')).flatMap((line) => {
  const columns = line.split('|').map((column) => column.trim());
  return (columns[3]?.match(/[A-Z]+-\d{2}(?!\d)/g) || []).map((id) => ({ id, owner: ownerName(columns[1]) }));
});
const activeApiMap = new Map(activeApis.map((api) => [api.id, api]));
const apiOwnerMismatches = apiAssignments.filter((row) => activeApiMap.has(row.id) && activeApiMap.get(row.id).owner !== row.owner).map((row) => ({ ...row, endpointOwner: activeApiMap.get(row.id).owner }));

const results = {
  generatedAt: new Date().toISOString(),
  scope: 'Static v1.5 task counts, references, dependency graph, summaries, and ownership. Semantic completeness and runtime behavior are not tested.',
  workItems: {
    count: tasks.length, storyPoints: tasks.reduce((sum, task) => sum + task.storyPoints, 0), dependencyEdges: tasks.reduce((sum, task) => sum + task.prerequisites.length, 0),
    duplicateIds: duplicates(tasks.map((task) => task.id)), unknownPrerequisites, cycles, laterSprintPrerequisites,
    bySprint, byOwner, byPart, summaryMismatches,
    unassignedFrontend: tasks.filter((task) => task.owner === 'FE 담당자').map((task) => task.id).sort(),
    assignmentCount: implementationAssignments.length,
    duplicateAssignments: duplicates(implementationAssignments.map((row) => row.id)),
    missingAssignments: difference(tasks.map((task) => task.id), implementationAssignments.map((row) => row.id)),
    unknownAssignments: difference(implementationAssignments.map((row) => row.id), tasks.map((task) => task.id)),
    ownerMismatches: implementationOwnerMismatches,
  },
  requirements: {
    sourceCount: requirementIds.length, referencedUniqueCount: referencedRequirements.length, duplicateSourceIds: duplicates(requirementIds),
    missingFromTasks: difference(requirementIds, referencedRequirements), unknownReferences: difference(referencedRequirements, requirementIds),
  },
  apis: {
    registeredCount: apis.length, activeCount: activeApis.length, deprecatedCount: deprecatedApis.length, assignmentCount: apiAssignments.length,
    duplicateEndpointIds: duplicates(apis.map((api) => api.id)), duplicateAssignments: duplicates(apiAssignments.map((api) => api.id)),
    missingAssignments: difference(activeApis.map((api) => api.id), apiAssignments.map((api) => api.id)),
    inactiveOrUnknownAssignments: difference(apiAssignments.map((api) => api.id), activeApis.map((api) => api.id)), ownerMismatches: apiOwnerMismatches,
  },
  tasks,
};
// 2026-09-09: FR-AI-022 and the synchronous/stateless AI API revision are in Develop.
// Keep coverage/reference assertions below: matching counts alone is not completion.
for (const [label, actual, expected] of [['work count', tasks.length, 100], ['story points', results.workItems.storyPoints, 277], ['dependency edges', results.workItems.dependencyEdges, 230], ['requirements count', requirementIds.length, 292], ['active APIs', activeApis.length, 110], ['deprecated APIs', deprecatedApis.length, 14], ['unassigned FE count', results.workItems.unassignedFrontend.length, 0]]) check(label, actual, expected);
for (const [section, value] of Object.entries({ workItems: results.workItems, requirements: results.requirements, apis: results.apis })) {
  for (const [key, entries] of Object.entries(value)) {
    if (Array.isArray(entries) && key !== 'unassignedFrontend') check(`${section}.${key}`, entries.length, 0);
  }
}
results.validationErrors = errors;
results.passed = errors.length === 0;
fs.mkdirSync(path.dirname(outputPath), { recursive: true });
fs.writeFileSync(outputPath, JSON.stringify(results, null, 2) + '\n', 'utf8');
console.log(JSON.stringify({ passed: results.passed, workItems: results.workItems.count, dependencyEdges: results.workItems.dependencyEdges, storyPoints: results.workItems.storyPoints, requirements: results.requirements.sourceCount, activeApis: results.apis.activeCount, unassignedFrontend: results.workItems.unassignedFrontend, validationErrors: errors, outputPath }, null, 2));
process.exitCode = results.passed ? 0 : 1;
