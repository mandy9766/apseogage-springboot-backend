const fs = require('fs');
const path = require('path');
const crypto = require('crypto');
const cp = require('child_process');
const repo = path.resolve(__dirname, '../../..');
const walk = p => fs.readdirSync(p, {withFileTypes:true}).flatMap(e => e.isDirectory() ? walk(path.join(p,e.name)) : [path.join(p,e.name)]);
// Include review Markdown too; SQL/JSON/code/binary artifacts are not Markdown inputs.
const all = [path.join(repo,'README.md'), ...walk(path.join(repo,'docs')).filter(p=>p.endsWith('.md') || p === path.join(repo,'docs/ERD.sql') || p === path.join(repo,'docs/아키텍쳐.html'))];
const files = all.filter(p => p.endsWith('.md'));
const source = new Map(all.map(p => [p,fs.readFileSync(p,'utf8')]));
const snapshot = Object.fromEntries(all.map(p => [path.relative(repo,p), crypto.createHash('sha256').update(fs.readFileSync(p)).digest('hex')]));
const git = args => cp.execFileSync('git',['-c','core.quotepath=false','-c','core.safecrlf=false',...args],{cwd:repo,encoding:'utf8'}).trim();
const state = {branch:git(['branch','--show-current']),head:git(['rev-parse','HEAD']),status:git(['status','--porcelain=v1','--untracked-files=all'])};
const snapshotPath = path.join(__dirname,'../evidence/source-snapshot.json');
let changedSinceSnapshot = null;
if (fs.existsSync(snapshotPath)) {
  const prior=JSON.parse(fs.readFileSync(snapshotPath,'utf8'));
  changedSinceSnapshot=[...new Set([...Object.keys(prior.files),...Object.keys(snapshot)])].filter(p=>prior.files[p]!==snapshot[p]);
} else fs.writeFileSync(snapshotPath,JSON.stringify({state,files:snapshot},null,2));
const result = {scope:{markdownFiles:files.length,otherFiles:all.length-files.length},state,counts:{fences:0,jsonBlocks:0,tables:0,tableRows:0,localLinks:0,externalLinksNotFetched:0,requirementReferences:0,apiReferences:0},issues:[],changedSinceSnapshot};
const issue = (kind,file,line,detail) => result.issues.push({kind,file:path.relative(repo,file).replaceAll('\\','/'),line,detail});
function cleanLines(text) {
  let fence=null;
  return text.split(/\r?\n/).map(line=>{
    const m=line.match(/^\s{0,3}(`{3,}|~{3,})(.*)$/);
    if(m){if(!fence)fence=m[1];else if(m[1][0]===fence[0]&&m[1].length>=fence.length&&!m[2].trim())fence=null;return '';}
    return fence?'':line;
  });
}
function cells(line){
  return line.trim().replace(/^\|/,'').replace(/\|$/,'').split(/(?<!\\)\|/).map(x=>x.trim());
}
const anchors=new Map();
function getAnchors(file){
  if(anchors.has(file)) return anchors.get(file);
  const text=source.get(file) ?? fs.readFileSync(file,'utf8');
  const ids=new Set(); const seen=new Map();
  for(const line of cleanLines(text)) {
    for(const m of line.matchAll(/<(?:a|h[1-6]|div|section)\b[^>]*\b(?:id|name)=["']([^"']+)["']/g)) ids.add(m[1]);
    const m=line.match(/^ {0,3}#{1,6}\s+(.+?)(?:\s+#+\s*)?$/);
    if(m){
      let slug=m[1].replace(/<[^>]+>/g,'').replace(/\[([^\]]*)\]\([^)]*\)/g,'$1').toLowerCase().replace(/[^\p{L}\p{N}\p{M}_\-\s]/gu,'').replace(/ /g,'-');
      const n=seen.get(slug)||0;seen.set(slug,n+1);ids.add(n?`${slug}-${n}`:slug);
    }
  }
  anchors.set(file,ids);return ids;
}
const reqIds=new Set();
for(const f of files.filter(p=>path.dirname(p)===path.join(repo,'docs/requirements'))){
  for(const line of source.get(f).split(/\r?\n/)){const m=line.match(/^\|\s*((?:FR-[A-Z]+|NFR|BR)-\d{3})\s*\|/);if(m)reqIds.add(m[1]);}
}
const apiIds=new Set();const endpointFiles=files.filter(p=>path.dirname(p)===path.join(repo,'docs/api-spec/endpoints')&&path.basename(p)!=='README.md');
const apiStates={};const apiCounts=[];
for(const f of endpointFiles){
  const rows=[]; const detail=[];
  for(const [i,line] of source.get(f).split(/\r?\n/).entries()){
    let m=line.match(/^\|\s*`([A-Z]+-\d{2})`\s*\|/);
    if(m){const cs=cells(line);rows.push(m[1]);apiIds.add(m[1]);apiStates[cs[4].replaceAll('`','')]=(apiStates[cs[4].replaceAll('`','')]||0)+1;}
    m=line.match(/^## \[([A-Z]+-\d{2})\]/);if(m)detail.push(m[1]);
  }
  if(JSON.stringify(rows)!==JSON.stringify(detail)) issue('api_summary_detail_mismatch',f,1,{rows,detail});
  apiCounts.push({file:path.basename(f),summary:rows.length,detail:detail.length});
}
const apiPrefixes=[...new Set([...apiIds].map(x=>x.split('-')[0]))].join('|');
for(const file of files){
  const text=source.get(file),lines=text.split(/\r?\n/),plain=cleanLines(text);
  let fence=null,body=[],start=0,lang='';
  for(let i=0;i<lines.length;i++){
    const line=lines[i],m=line.match(/^\s{0,3}(`{3,}|~{3,})(.*)$/);
    if(m&&!fence){fence=m[1];lang=m[2].trim().toLowerCase();start=i+1;body=[];result.counts.fences++;}
    else if(m&&m[1][0]===fence?.[0]&&m[1].length>=fence.length&&!m[2].trim()){
      if(lang==='json'){result.counts.jsonBlocks++;try{JSON.parse(body.join('\n'));}catch(e){issue('invalid_json',file,start,e.message);}}
      fence=null;
    } else if(fence)body.push(line);
    if(/^\s*(<{7}|={7}|>{7})(\s|$)/.test(line)&&!fence) issue('conflict_marker_candidate',file,i+1,line);
  }
  if(fence)issue('unclosed_fence',file,start,fence);
  for(let i=0;i<plain.length;i++){
    if(!/^\s*\|/.test(plain[i]))continue;
    const n=cells(plain[i]).length;
    if(i+1<plain.length&&cells(plain[i+1]).every(c=>/^:?-{3,}:?$/.test(c))){
      result.counts.tables++;
      let j=i+1;
      while(j<plain.length&&/^\s*\|/.test(plain[j])){
        result.counts.tableRows++;
        if(cells(plain[j]).length!==n)issue('table_column_mismatch',file,j+1,{expected:n,actual:cells(plain[j]).length,text:plain[j]});
        j++;
      }
      i=j-1;
    }
  }
  for(let i=0;i<plain.length;i++){
    let line=plain[i];
    for(const m of line.matchAll(/\[[^\]]*\]\((<[^>]*>|[^\n)]*)\)/g)){
      let target=m[1].trim().replace(/^<|>$/g,'').replace(/\s+["'][^"']*["']$/,'');
      if(/^(?:https?:|mailto:|app:|codex:|data:)/i.test(target)){result.counts.externalLinksNotFetched++;continue;}
      if(!target)continue;
      result.counts.localLinks++;
      const [dest,anchor]=target.split('#');
      let decoded;try{decoded=decodeURIComponent(dest);}catch(e){issue('invalid_link_encoding',file,i+1,target);continue;}
      const resolved=dest?path.resolve(path.dirname(file),decoded):file;
      if(!fs.existsSync(resolved)){issue('missing_link_target',file,i+1,target);continue;}
      if(anchor&&resolved.endsWith('.md')){
        const a=decodeURIComponent(anchor);
        if(!getAnchors(resolved).has(a)) issue('missing_anchor_candidate',file,i+1,target);
      }
    }
    for(const m of line.matchAll(/(?<![A-Z-])(?:FR-[A-Z]+|NFR|BR)-\d{3}(?!\d)/g)){
      result.counts.requirementReferences++;
      if(!reqIds.has(m[0]))issue('unknown_requirement_reference',file,i+1,m[0]);
    }
    for(const m of line.matchAll(new RegExp(`(?<![A-Z-])(?:${apiPrefixes})-\\d{2}(?!\\d)`,'g'))){
      result.counts.apiReferences++;
      if(!apiIds.has(m[0]))issue('unknown_api_reference',file,i+1,m[0]);
    }
  }
}
result.requirements=reqIds.size;result.apis={unique:apiIds.size,categories:endpointFiles.length,status:apiStates,files:apiCounts};
try{git(['diff','--check']);result.diffCheck='PASS';}catch(e){result.diffCheck={status:'FAIL',output:e.stdout};}
fs.writeFileSync(path.join(__dirname,'../evidence/structural-results.json'),JSON.stringify(result,null,2));
console.log(JSON.stringify(result,null,2));
