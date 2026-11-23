const fs=require('fs'),path=require('path');
const root=path.resolve(__dirname,'../../..'),read=p=>fs.readFileSync(path.join(root,p),'utf8');
const requirementRows=text=>[...text.matchAll(/^\|\s*((?:FR-[A-Z]+|NFR|BR)-\d{3})\s*\|[^\r\n]+/gm)].map(m=>({id:m[1],row:m[0].trim()}));
const split=fs.readdirSync(path.join(root,'docs/requirements')).filter(f=>f.endsWith('.md')).flatMap(f=>requirementRows(read('docs/requirements/'+f)));
const integrated=requirementRows(read('docs/요구사항 정의서.md'));
const mismatches=[...new Set([...split,...integrated].map(x=>x.id))].filter(id=>split.find(x=>x.id===id)?.row!==integrated.find(x=>x.id===id)?.row);
const duplicates=rows=>rows.map(x=>x.id).filter((x,i,a)=>a.indexOf(x)!==i);
const endpointNames=fs.readdirSync(path.join(root,'docs/api-spec/endpoints')).filter(f=>f.endsWith('.md')&&f!=='README.md');
const contracts=[],sectionRefs=[];
const actualSections=new Set([...read('docs/api-spec/common.md').matchAll(/^##\s+(\d+(?:\.\d+)?)(?:\.\s|\s)/gm)].map(m=>m[1]));
for(const f of endpointNames){
 const text=read('docs/api-spec/endpoints/'+f);
 const sections=[...text.matchAll(/^## \[([A-Z]+-\d{2})\][^\r\n]*\r?\n([\s\S]*?)(?=^## \[[A-Z]+-\d{2}\]|$(?![\s\S]))/gm)];
 const summary=[...text.matchAll(/^\| `([A-Z]+-\d{2})` \| ([^\r\n]+)/gm)].map(m=>({id:m[1],cells:m[2].split(/(?<!\\)\|/).map(x=>x.trim().replaceAll('`',''))}));
 for(const s of summary){
   const body=sections.find(m=>m[1]===s.id)?.[2]||'';
   const active=s.cells[3]!=='DEPRECATED';
   contracts.push({id:s.id,file:f,method:s.cells[1],url:s.cells[2],status:s.cells[3],request:/^###\s+(?:\d+\.\s*)?Request/m.test(body),response:/^###\s+(?:\d+\.\s*)?Response/m.test(body),error:/오류 계약|^###\s+(?:\d+\.\s*)?Status/m.test(body),checks:active?[...body.matchAll(/^- \[ \]/gm)].length:0,hasCheckSection:/검증 (?:항목|기준)/.test(body)});
 }
 for(const m of text.matchAll(/공통규약\s*§(\d+(?:\.\d+)?)/g))sectionRefs.push({file:f,line:text.slice(0,m.index).split('\n').length,section:m[1],exists:actualSections.has(m[1])});
}
const active=contracts.filter(x=>x.status!=='DEPRECATED');
function simulate(events){
 let balance=1000000,min=balance,firstGap=null,cashIn=0,cashOut=0;
 for(const e of events){balance+=e.amount;min=Math.min(min,balance);if(balance<0&&!firstGap)firstGap=e.date;if(e.amount>0)cashIn+=e.amount;else cashOut-=e.amount;}
 return {monthly:{cashIn,cashOut,netCashFlow:cashIn-cashOut,endingBalance:balance},minimumBalance:min,firstCashGapAt:firstGap,maximumShortfall:Math.max(0,-min)};
}
const before=simulate([{date:'2026-09-10',amount:-1500000},{date:'2026-09-20',amount:2000000}]);
const after=simulate([{date:'2026-09-10',amount:2000000},{date:'2026-09-20',amount:-1500000}]);
const out={requirements:{split:split.length,integrated:integrated.length,mismatches,duplicates:{split:duplicates(split),integrated:duplicates(integrated)}},api:{total:contracts.length,active:active.length,duplicateIds:duplicates(contracts),duplicateRoutes:contracts.map(x=>x.method+' '+x.url).filter((x,i,a)=>a.indexOf(x)!==i),missingSections:active.filter(x=>!x.request||!x.response||!x.error),checks:active.reduce((n,c)=>n+c.checks,0),missingCheckSection:active.filter(x=>!x.hasCheckSection).map(x=>x.id)},legacySectionReferences:{total:sectionRefs.length,invalid:sectionRefs.filter(x=>!x.exists).length,invalidFiles:new Set(sectionRefs.filter(x=>!x.exists).map(x=>x.file)).size,actualSections:[...actualSections],details:sectionRefs.filter(x=>!x.exists)},riskCounterexample:{before,after,identicalMonthly:JSON.stringify(before.monthly)===JSON.stringify(after.monthly),differentRisk:before.minimumBalance!==after.minimumBalance},scope:'Static contract structure and deterministic in-memory counterexample; no application or database execution'};
fs.writeFileSync(path.join(__dirname,'../evidence/contracts-results.json'),JSON.stringify(out,null,2));
console.log(JSON.stringify({...out,legacySectionReferences:{...out.legacySectionReferences,details:undefined}},null,2));

const failures = mismatches.length + duplicates(split).length + duplicates(integrated).length + out.api.duplicateIds.length + out.api.duplicateRoutes.length + out.api.missingSections.length + out.api.missingCheckSection.length + out.legacySectionReferences.invalid;
process.exitCode = failures === 0 && out.riskCounterexample.identicalMonthly && out.riskCounterexample.differentRisk ? 0 : 1;
