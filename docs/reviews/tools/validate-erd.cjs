const fs=require('fs'),path=require('path'),crypto=require('crypto');
const input=path.resolve(__dirname,'../input/ERD-provided-2026-09-07.sql');
const old=path.resolve(__dirname,'../input/ERD-repository-before-2026-09-07.sql');
function parse(file){
 const text=fs.readFileSync(file,'utf8').replace(/^\uFEFF/,'');
 const tables=[],issues=[],comments=[];
 for(const m of text.matchAll(/CREATE TABLE `([^`]+)`\s*\(([\s\S]*?)\r?\n\);/g)){
   const line=text.slice(0,m.index).split('\n').length;
   const columns=[];
   m[2].split(/\r?\n/).forEach((s,i)=>{
     const c=s.match(/^\s*`([^`]+)`\s+(.+?)(?:\s+COMMENT\s+'(.*)')?,?\s*$/);
     if(c){columns.push({name:c[1],definition:c[2],line:line+i,comment:c[3]||''});if(c[3])comments.push({table:m[1],column:c[1],line:line+i,text:c[3]});}
     else if(s.trim())issues.push({kind:'unparsed_column',table:m[1],line:line+i,text:s});
   });
   tables.push({name:m[1],line,columns});
 }
 const pk=[];
 for(const m of text.matchAll(/ALTER TABLE `([^`]+)` ADD CONSTRAINT `([^`]+)` PRIMARY KEY\s*\(([\s\S]*?)\);/g)){
  pk.push({table:m[1],name:m[2],columns:[...m[3].matchAll(/`([^`]+)`/g)].map(x=>x[1]),line:text.slice(0,m.index).split('\n').length});
 }
 for(const t of tables){
  if(tables.filter(x=>x.name===t.name).length!==1)issues.push({kind:'duplicate_table',table:t.name});
  const keys=pk.filter(x=>x.table===t.name);
  if(keys.length!==1)issues.push({kind:'primary_key_count',table:t.name,count:keys.length});
  const names=t.columns.map(x=>x.name);
  if(new Set(names).size!==names.length)issues.push({kind:'duplicate_column',table:t.name});
  for(const k of keys)for(const n of k.columns)if(!names.includes(n))issues.push({kind:'missing_pk_column',table:t.name,column:n});
 }
 for(const k of pk)if(!tables.some(t=>t.name===k.table))issues.push({kind:'missing_pk_table',table:k.table});
 // Physical DDL only: remove inline COMMENT text and full-line SQL comments.
 const ddl=text.split(/\r?\n/).map(s=>s.replace(/\s+COMMENT\s+'.*'\s*,?\s*$/,'').replace(/^\s*--.*$/,'')).join('\n');
 const count=re=>[...ddl.matchAll(re)].length;
 return {file,sha256:crypto.createHash('sha256').update(fs.readFileSync(file)).digest('hex'),lines:text.split(/\r?\n/).length,tables,primaryKeys:pk,comments,issues,counts:{tables:tables.length,columns:tables.reduce((n,t)=>n+t.columns.length,0),primaryKeys:pk.length,foreignKeys:count(/\bFOREIGN\s+KEY\b/gi),references:count(/\bREFERENCES\b/gi),uniqueConstraints:count(/\bUNIQUE\b/gi),checkConstraints:count(/\bCHECK\s*\(/gi),indexes:count(/\bCREATE\s+(?:UNIQUE\s+)?INDEX\b/gi),schemas:count(/\bCREATE\s+SCHEMA\b/gi),publicIdColumns:tables.filter(t=>t.columns.some(c=>c.name==='public_id')).length,inlineComments:comments.length}};
}
const current=parse(input),previous=parse(old);
const names=x=>x.tables.map(t=>t.name);
const schemaChanges={added:names(current).filter(x=>!names(previous).includes(x)),removed:names(previous).filter(x=>!names(current).includes(x))};
const duplicateIntent=current.comments.filter(c=>/UNIQUE\s*\(/i.test(c.text));
const logicalRefs=current.comments.flatMap(c=>[...c.text.matchAll(/(?:논리 FK\s*->|\bFK\s*->)\s*([a-z_]+)\.([A-Z_]+)/g)].map(m=>({...c,schema:m[1],target:m[2],targetExists:names(current).includes(m[2])})));
const reqText=fs.readdirSync(path.resolve(__dirname,'../../requirements')).filter(f=>f.endsWith('.md')).map(f=>fs.readFileSync(path.resolve(__dirname,'../../requirements',f),'utf8')).join('\n');
const ids=new Set([...reqText.matchAll(/^\|\s*((?:FR-[A-Z]+|BR|NFR)-\d{3})\s*\|/gm)].map(m=>m[1]));
const unknownRequirements=current.comments.flatMap(c=>[...c.text.matchAll(/\b(?:FR-[A-Z]+|NFR|BR)-\d{3}\b/g)].filter(m=>!ids.has(m[0])).map(m=>({table:c.table,column:c.column,line:c.line,id:m[0]})));
const out={current,previous:{file:previous.file,sha256:previous.sha256,counts:previous.counts},schemaChanges,uniqueMentionedOnlyInComments:duplicateIntent,logicalReferences:logicalRefs,unknownRequirements};
fs.writeFileSync(path.join(__dirname,'../evidence/erd-results.json'),JSON.stringify(out,null,2));
console.log(JSON.stringify({current:current.counts,previous:previous.counts,issues:current.issues,schemaChanges,uniqueMentionedOnlyInComments:duplicateIntent,missingLogicalTargetTables:logicalRefs.filter(x=>!x.targetExists),unknownRequirements},null,2));
