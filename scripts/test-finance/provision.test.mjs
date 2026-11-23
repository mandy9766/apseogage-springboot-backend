import test from 'node:test';
import assert from 'node:assert/strict';
import { mkdtemp, readFile, writeFile } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { run } from './provision.mjs';
import { request } from './provider-client.mjs';

const businessId = 'biz_01JQXJ6H0MAYR4G5AJNP9Z4V6C';
const base = { businessId, runId: 'dedicated-1' };
test('default is offline and needs no secrets', async () => {
  let calls = 0;
  const result = await run(base, { transport: () => { calls++; throw Error('network'); }, env: {} });
  assert.equal(result.mode, 'DRY_RUN'); assert.equal(calls, 0);
});
test('writes require explicit matching confirmation', async () => {
  await assert.rejects(run({ ...base, apply: true, confirmBusinessId: 'wrong' }), /CONFIRMATION_REQUIRED/);
});
test('transport confines host and disallows redirects', async () => {
  await assert.rejects(request('https://evil.example/ssafy/api/v1/member/search', {}, {transport: async () => ({})}), /ENDPOINT_DENIED/);
  let opts;
  await assert.rejects(request('member/search', {apiKey: 'key', userId: 'x'}, {transport: async (_url, o) => { opts=o; return {status:302, json:async()=>({})}; }}), /UPSTREAM_HTTP_302/);
  assert.equal(opts.redirect, 'error'); assert.ok(opts.signal);
});
test('invalid upstream envelope is rejected without echoing its body', async () => {
  await assert.rejects(request('edu/demandDeposit/inquireDemandDepositList', {}, {transport: async()=>({ok:true,json:async()=>({Header:{responseCode:'E4004'}, secret:'sensitive'})})}), e => e.message === 'UPSTREAM_RESPONSE_E4004');
});
test('HTTP failure exposes only numeric status and an allowlisted response code', async () => {
  await assert.rejects(request('edu/creditCard/createCreditCardTransaction', {}, {transport: async()=>({ok:false,status:400,json:async()=>({responseCode:'Q1001',responseMessage:'APIKEY=my-secret',cardNo:'1234567890123456'})})}), e=>e.message==='UPSTREAM_HTTP_400_Q1001');
  await assert.rejects(request('edu/creditCard/createCreditCardTransaction', {}, {transport: async()=>({ok:false,status:500,json:async()=>({responseCode:'Q1001_SECRETKEY',responseMessage:'CVC=999'})})}), e=>e.message==='UPSTREAM_HTTP_500');
});
test('member search permits documented exact not-found, but inspect still lists public catalogs', async () => {
  const paths=[];
  const transport=async (url,opts)=>{paths.push(url); const name=url.split('/').at(-1); if(name==='search') return {ok:false,status:400,json:async()=>({responseCode:'E4003',responseMessage:'private'})}; assert.ok(!('userKey' in JSON.parse(opts.body).Header)); const rec=name==='inquireDemandDepositList'?[{accountTypeUniqueNo:'ap'}]:name==='inquireCreditCardList'?[{cardUniqueNo:'cp'}]:[{merchantId:7}]; return {ok:true,json:async()=>({Header:{responseCode:'H0000'},REC:rec})};};
  const result=await run({...base,inspect:true},{env:{SSAFY_FINANCE_API_KEY:'key'},transport});
  assert.equal(result.memberFound,false);
  assert.deepEqual(result.accountProducts,[{id:'ap'}]);
  assert.deepEqual(result.cardProducts,[{id:'cp'}]);
  assert.deepEqual(result.merchants,[{id:'7'}]);
  assert.equal(paths.length,4);
  assert.match(paths[0],/member\/search$/);
  assert.ok(paths.some(url=>url.endsWith('/edu/creditCard/inquireMerchantList')));
});
test('member create endpoint uses canonical /member without a redirect-sensitive trailing slash', async () => {
  const calls=[];
  const transport=async url=>{calls.push(url); if(url.endsWith('/member/search')) return {ok:false,status:400,json:async()=>({responseCode:'E4003'})}; if(url.endsWith('/member')) return {ok:true,json:async()=>({userId:`${businessId}@apseogage.local`,userKey:'user'})}; throw Error('stop');};
  const dir=await mkdtemp(join(tmpdir(),'member-create-'));
  const options={...base,apply:true,confirmBusinessId:businessId,journal:join(dir,'run.json'),accountProduct:'ap',cardProduct:'cp',merchantId:'7',withdrawalDay:'2',limitAmount:100000};
  await assert.rejects(run(options,{env:{SSAFY_FINANCE_API_KEY:'key',SSAFY_FINANCE_JOURNAL_HMAC_KEY:'hmac'},transport}),e=>e.message==='UPSTREAM_TRANSPORT');
  assert.ok(calls.some(url=>url.endsWith('/member')));
  assert.ok(calls.every(url=>!url.endsWith('/member/')));
});
test('a different member search error is not treated as missing', async () => {
  const transport=async()=>({ok:false,status:400,json:async()=>({responseCode:'E4004',responseMessage:'secret'})});
  await assert.rejects(run({...base,inspect:true},{env:{SSAFY_FINANCE_API_KEY:'key'},transport}), e=>e.message==='PROVIDER_KEY_INVALID');
});
test('pending stage never retries and journal binding is checked', async () => {
  const dir=await mkdtemp(join(tmpdir(),'finance-test-')); const journal=join(dir,'journal.json');
  await writeFile(journal,JSON.stringify({version:1,businessId,runId:'dedicated-1', stages:{member:{status:'pending'}}}));
  const options={...base,apply:true,confirmBusinessId:businessId,journal,accountProduct:'p',cardProduct:'c',merchantId:'1',withdrawalDay:'1',limitAmount:100000};
  await assert.rejects(run(options,{env:{SSAFY_FINANCE_API_KEY:'key',SSAFY_FINANCE_JOURNAL_HMAC_KEY:'hmac'},transport:()=>{throw Error('should not call')}}), /JOURNAL_INTEGRITY/);
  assert.match(await readFile(journal,'utf8'), /pending/);
  await assert.rejects(run({...options,runId:'different'},{env:{SSAFY_FINANCE_API_KEY:'key',SSAFY_FINANCE_JOURNAL_HMAC_KEY:'hmac'},transport:()=>{throw Error('should not call')}}), /JOURNAL_BINDING/);
});
test('an account creation that returns a preexisting number stays pending on replay', async () => {
  const dir=await mkdtemp(join(tmpdir(),'finance-collision-')); const journal=join(dir,'journal.json');
  const options={...base,apply:true,confirmBusinessId:businessId,journal,accountProduct:'prod',cardProduct:'cardprod',merchantId:'7',withdrawalDay:'2',limitAmount:100000};
  const env={SSAFY_FINANCE_API_KEY:'key',SSAFY_FINANCE_JOURNAL_HMAC_KEY:'hmac'};
  let writes=0;
  const transport=async(url)=>{
    const name=url.split('/').at(-1);
    if(name==='search') return {ok:true,json:async()=>({userId:`${businessId}@apseogage.local`,userKey:'user'})};
    const rec= name==='inquireDemandDepositList'?[{accountTypeUniqueNo:'prod'}]:name==='inquireCreditCardList'?[{cardUniqueNo:'cardprod'}]:name==='inquireMerchantList'?[{merchantId:7}]:name==='inquireDemandDepositAccountList'?[{accountNo:'OLD'}]:name==='createDemandDepositAccount'?(writes++,{accountNo:'OLD'}):null;
    if(rec===null) throw Error('unexpected write');
    return {ok:true,json:async()=>({Header:{responseCode:'H0000'},REC:rec})};
  };
  await assert.rejects(run(options,{env,transport}),e=>e.message==='INVENTORY_MISMATCH');
  await assert.rejects(run(options,{env,transport}),e=>e.message==='PENDING_RECONCILIATION');
  assert.equal(writes,1);
  assert.equal(JSON.parse(await readFile(journal,'utf8')).stages.account1.status,'pending');
});
test('an existing same-journal lock prevents all provider calls', async () => {
  const dir=await mkdtemp(join(tmpdir(),'finance-lock-')); const journal=join(dir,'journal.json');
  await writeFile(journal+'.lock','held'); let calls=0;
  const options={...base,apply:true,confirmBusinessId:businessId,journal,accountProduct:'p',cardProduct:'c',merchantId:'1',withdrawalDay:'1',limitAmount:100000};
  await assert.rejects(run(options,{env:{SSAFY_FINANCE_API_KEY:'key',SSAFY_FINANCE_JOURNAL_HMAC_KEY:'hmac'},transport:()=>{calls++;}}),e=>e.message==='JOURNAL_LOCKED');
  assert.equal(calls,0);
});
test('a second runner cannot enter while the first holds the journal lock', async () => {
  const dir=await mkdtemp(join(tmpdir(),'finance-contention-')); const journal=join(dir,'journal.json');
  const options={...base,apply:true,confirmBusinessId:businessId,journal,accountProduct:'p',cardProduct:'c',merchantId:'1',withdrawalDay:'1',limitAmount:100000};
  const env={SSAFY_FINANCE_API_KEY:'key',SSAFY_FINANCE_JOURNAL_HMAC_KEY:'hmac'};
  let entered; const started=new Promise(resolve=>{entered=resolve;}); let release; const gate=new Promise(resolve=>{release=resolve;});
  const first=run(options,{env,transport:async()=>{entered(); await gate; throw Error('offline');}});
  await started;
  let secondCalls=0;
  await assert.rejects(run(options,{env,transport:()=>{secondCalls++;}}),e=>e.message==='JOURNAL_LOCKED');
  assert.equal(secondCalls,0);
  release(); await assert.rejects(first,e=>e.message==='UPSTREAM_TRANSPORT');
});
test('dedicated resources are created once and a completed rerun repeats no writes', async () => {
  const dir=await mkdtemp(join(tmpdir(),'finance-apply-')); const journal=join(dir,'journal.json');
  const options={...base,apply:true,confirmBusinessId:businessId,journal,accountProduct:'prod',cardProduct:'cardprod',merchantId:'7',withdrawalDay:'2',limitAmount:100000};
  const env={SSAFY_FINANCE_API_KEY:'topsecret',SSAFY_FINANCE_JOURNAL_HMAC_KEY:'separate-secret'};
  const accounts=[{accountNo:'PREEXISTING',accountTypeUniqueNo:'prod'}],cards=[]; const writes=[]; const tx=[]; const bankTx=[];
  let currentDate='20260918',reuseCard=false;
  const transport=async (url,opts)=>{
    const name=url.split('/').at(-1), body=JSON.parse(opts.body);
    if(name==='search') return {ok:true,json:async()=>({userId:`${businessId}@apseogage.local`,userKey:'user-secret'})};
    let rec;
    switch(name) {
      case 'inquireDemandDepositList': assert.ok(!('userKey' in body.Header)); rec=[{accountTypeUniqueNo:'prod',accountName:'existing'}]; break;
      case 'inquireCreditCardList': assert.ok(!('userKey' in body.Header)); rec=[{cardUniqueNo:'cardprod',cardName:'existing'}]; break;
      case 'inquireMerchantList': assert.ok(!('userKey' in body.Header)); rec=[{merchantId:7,merchantName:'known'}]; break;
      case 'inquireDemandDepositAccountList': rec=accounts; break;
      case 'inquireSignUpCreditCardList': rec=cards; break;
      case 'inquireTransactionHistoryList': rec={totalCount:String(bankTx.filter(v=>v.accountNo===body.accountNo&&v.transactionDate>=body.startDate&&v.transactionDate<=body.endDate).length),list:bankTx.filter(v=>v.accountNo===body.accountNo&&v.transactionDate>=body.startDate&&v.transactionDate<=body.endDate)}; break;
      case 'createDemandDepositAccount': rec={accountNo:`NEW${accounts.length}`}; accounts.push({...rec,accountTypeUniqueNo:'prod'}); writes.push([name,body]); break;
      case 'createCreditCard': rec={cardNo:'CARDSECRET'}; if(!reuseCard) cards.push({...rec,cvc:'CVCSECRET',cardUniqueNo:'cardprod',withdrawalAccountNo:body.withdrawalAccountNo}); writes.push([name,body]); break;
      case 'createCreditCardTransaction': assert.equal(typeof body.merchantId,'string'); assert.equal(typeof body.paymentBalance,'string'); rec={transactionUniqueNo:String(tx.length+1),paymentBalance:body.paymentBalance,transactionDate:currentDate}; tx.push({transactionUniqueNo:rec.transactionUniqueNo,transactionBalance:body.paymentBalance,transactionDate:currentDate}); writes.push([name,body]); break;
      case 'inquireCreditCardTransactionList': rec={transactionList:tx.filter(v=>v.transactionDate>=body.startDate&&v.transactionDate<=body.endDate)}; break;
      default: if(name.startsWith('updateDemandDepositAccount')) {rec={transactionUniqueNo:String(100+writes.length)}; bankTx.push({...rec,accountNo:body.accountNo,transactionBalance:body.transactionBalance,transactionDate:currentDate}); writes.push([name,body]);} else throw Error('unexpected endpoint');
    }
    return {ok:true,json:async()=>({Header:{responseCode:'H0000'},REC:rec})};
  };
  const first=await run(options,{env,transport,clock:()=>new Date('2026-09-18T05:00:00Z')});
  currentDate='20260919';
  const second=await run(options,{env,transport,clock:()=>new Date('2026-09-19T05:00:00Z')});
  assert.equal(first.purchases,2); assert.equal(second.purchases,2); assert.equal(writes.length,8);
  assert.ok(writes.filter(([n])=>n.startsWith('updateDemandDepositAccount')).every(([,b])=>b.accountNo!=='PREEXISTING'));
  const persisted=await readFile(journal,'utf8');
  for(const secret of ['PREEXISTING','NEW1','NEW2','CARDSECRET','CVCSECRET','topsecret','user-secret','separate-secret']) assert.ok(!persisted.includes(secret));
  assert.ok(!JSON.stringify(first).includes('CARDSECRET'));
  const readDateCalls=[];
  const dateCheckingTransport=async (url,opts)=>{const name=url.split('/').at(-1),body=JSON.parse(opts.body); if(name==='inquireTransactionHistoryList'||name==='inquireCreditCardTransactionList') readDateCalls.push(body.startDate); return transport(url,opts);};
  await run(options,{env,transport:dateCheckingTransport,clock:()=>new Date('2026-09-19T05:00:00Z')});
  assert.deepEqual(readDateCalls,['20260918','20260918','20260918']);
  reuseCard=true;
  const collision={...options,runId:'dedicated-2',journal:join(dir,'collision.json')};
  await assert.rejects(run(collision,{env,transport,clock:()=>new Date('2026-09-19T05:00:00Z')}),e=>e.message==='INVENTORY_MISMATCH');
  const countAfterCollision=writes.length;
  await assert.rejects(run(collision,{env,transport,clock:()=>new Date('2026-09-19T05:00:00Z')}),e=>e.message==='PENDING_RECONCILIATION');
  assert.equal(writes.length,countAfterCollision);
  assert.equal(JSON.parse(await readFile(collision.journal,'utf8')).stages.card.status,'pending');
  const changed=JSON.parse(persisted);
  changed.stages.purchase1.amount=999999;
  await writeFile(journal,JSON.stringify(changed));
  await assert.rejects(run(options,{env,transport}),e=>e.message==='JOURNAL_INTEGRITY');
});
test('staged apply stops after accounts and card, then resumes without repeating writes', async () => {
  const dir=await mkdtemp(join(tmpdir(),'finance-stages-')); const journal=join(dir,'run.json');
  const baseOptions={...base,apply:true,confirmBusinessId:businessId,journal,accountProduct:'ap',cardProduct:'cp',merchantId:'7',withdrawalDay:'2',limitAmount:100000};
  const env={SSAFY_FINANCE_API_KEY:'key',SSAFY_FINANCE_JOURNAL_HMAC_KEY:'hmac'};
  let accounts=[],cards=[],bankTx=[],cardTx=[],failPurchaseOnce=true,phantomLedger=false; const writes=[],paths=[];
  const transport=async(url,opts)=>{
    paths.push(url);const name=url.split('/').at(-1),body=JSON.parse(opts.body);
    if(name==='search') return {ok:true,json:async()=>({userId:`${businessId}@apseogage.local`,userKey:'user'})};
    if(name==='createCreditCardTransaction'&&failPurchaseOnce){failPurchaseOnce=false;writes.push('purchase1-failed');return {ok:false,status:400,json:async()=>({responseCode:'Q1001',responseMessage:'CVC=secret'})};}
    let rec;
    switch(name){
      case 'inquireDemandDepositList':rec=[{accountTypeUniqueNo:'ap'}];break;
      case 'inquireCreditCardList':rec=[{cardUniqueNo:'cp'}];break;
      case 'inquireMerchantList':rec=[{merchantId:7}];break;
      case 'inquireDemandDepositAccountList':rec=accounts;break;
      case 'createDemandDepositAccount':rec={accountNo:`A${accounts.length+1}`};accounts.push(rec);writes.push(name);break;
      case 'updateDemandDepositAccountDeposit':case 'updateDemandDepositAccountWithdrawal':rec={transactionUniqueNo:String(bankTx.length+1)};bankTx.push({...rec,accountNo:body.accountNo,transactionBalance:body.transactionBalance});writes.push(name);break;
      case 'inquireTransactionHistoryList':rec={totalCount:String(bankTx.filter(x=>x.accountNo===body.accountNo).length),list:bankTx.filter(x=>x.accountNo===body.accountNo)};break;
      case 'inquireSignUpCreditCardList':rec=cards;break;
      case 'createCreditCard':rec={cardNo:'CARD'};cards.push({...rec,cvc:'CVC',cardUniqueNo:'cp',withdrawalAccountNo:body.withdrawalAccountNo});writes.push(name);break;
      case 'createCreditCardTransaction':assert.equal(typeof body.merchantId,'string');assert.equal(typeof body.paymentBalance,'string');rec={transactionUniqueNo:String(cardTx.length+1)};cardTx.push({...rec,transactionBalance:body.paymentBalance});writes.push(name);break;
      case 'inquireCreditCardTransactionList':rec=phantomLedger?{transactionList:[{transactionUniqueNo:'unknown',transactionBalance:12000}]}:cardTx.length?{transactionList:cardTx}:{};break;
      default:throw Error('unexpected route');
    }
    return {ok:true,json:async()=>({Header:{responseCode:'H0000'},REC:rec})};
  };
  const accountsResult=await run({...baseOptions,through:'accounts'},{env,transport});
  assert.equal(accountsResult.mode,'APPLIED_ACCOUNTS'); assert.equal(writes.length,5);
  assert.ok(!paths.some(url=>url.endsWith('/createCreditCard')));
  const cardResult=await run({...baseOptions,through:'card'},{env,transport});
  assert.equal(cardResult.mode,'APPLIED_CARD'); assert.equal(writes.length,6);
  assert.ok(paths.some(url=>url.endsWith('/edu/creditCard/inquireSignUpCreditCardList')));
  await assert.rejects(run({...baseOptions,through:'purchases'},{env,transport}),e=>e.message==='UPSTREAM_HTTP_400_Q1001');
  assert.equal(writes.length,7);
  await assert.rejects(run({...baseOptions,through:'purchases'},{env,transport}),e=>e.message==='PENDING_RECONCILIATION');
  phantomLedger=true;
  await assert.rejects(run({...baseOptions,through:'purchases',retryPendingPurchase1Once:true},{env,transport}),e=>e.message==='RETRY_LEDGER_NOT_EMPTY');
  assert.equal(writes.length,7);
  assert.equal(JSON.parse(await readFile(journal,'utf8')).recovery,undefined);
  phantomLedger=false;
  const retry=await run({...baseOptions,through:'purchases',retryPendingPurchase1Once:true},{env,transport});
  assert.equal(retry.mode,'RETRIED_PURCHASE1'); assert.equal(writes.length,8);
  const recovered=JSON.parse(await readFile(journal,'utf8'));
  assert.equal(recovered.recovery.attempts,1);
  assert.equal(recovered.recovery.originalPending.status,'pending');
  assert.equal(recovered.stages.purchase1.status,'completed');
  assert.equal(recovered.stages.purchase2,undefined);
  await assert.rejects(run({...baseOptions,through:'purchases',retryPendingPurchase1Once:true},{env,transport}),e=>e.message==='RETRY_ALREADY_USED');
  const final=await run({...baseOptions,through:'purchases'},{env,transport});
  assert.equal(final.mode,'APPLIED'); assert.equal(writes.length,9);
  assert.ok(paths.some(url=>url.endsWith('/edu/creditCard/createCreditCardTransaction')));
  assert.ok(paths.some(url=>url.endsWith('/edu/creditCard/inquireCreditCardTransactionList')));
});
