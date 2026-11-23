import { createHmac, randomBytes } from 'node:crypto';
import { readFile, writeFile, open, rename, unlink, mkdir } from 'node:fs/promises';
import { dirname, resolve } from 'node:path';
import { pathToFileURL } from 'node:url';
import { request, memberRequest } from './provider-client.mjs';

const stages=['member','account1','account2','deposit1','deposit2','withdraw1','card','purchase1','purchase2'];
const error=code=>{throw Error(code)};
const isObject=v=>v && typeof v==='object' && !Array.isArray(v);
const text=v=>typeof v==='string' && v.length>0;
const won=v=>Number.isSafeInteger(Number(v)) && Number(v)>=0;
const list=v=>Array.isArray(v)?v:error('UPSTREAM_STRUCTURE');
const obj=v=>isObject(v)?v:error('UPSTREAM_STRUCTURE');
const id=v=>text(String(v??''))?String(v):error('UPSTREAM_STRUCTURE');
const digest=(key,v)=>createHmac('sha256',key).update(v).digest('hex');
const fingerprint=(key,kind,v)=>digest(key,kind+'\0'+v);
const seoulDay=(date=new Date())=>new Intl.DateTimeFormat('en-CA',{timeZone:'Asia/Seoul',year:'numeric',month:'2-digit',day:'2-digit'}).format(date).replaceAll('-','');
const nowHeader=(name,apiKey,userKey)=>{
  const d=new Date(), seoul=new Date(d.toLocaleString('en-US',{timeZone:'Asia/Seoul'}));
  const date=[seoul.getFullYear(),String(seoul.getMonth()+1).padStart(2,'0'),String(seoul.getDate()).padStart(2,'0')].join('');
  const time=[seoul.getHours(),seoul.getMinutes(),seoul.getSeconds()].map(x=>String(x).padStart(2,'0')).join('');
  return {apiName:name,transmissionDate:date,transmissionTime:time,institutionCode:'00100',fintechAppNo:'001',apiServiceCode:name,institutionTransactionUniqueNo:String(BigInt('0x'+randomBytes(8).toString('hex')) % 100000000000000000000n).padStart(20,'0'),apiKey,...(userKey?{userKey}:{})};
};
function parse(options) {
  const {businessId,runId}=options;
  if(!/^biz_[0-9A-HJKMNP-TV-Z]{26}$/.test(businessId??'') || !/^[a-zA-Z0-9_-]{1,64}$/.test(runId??'')) error('INVALID_INPUT');
  if(options.through && !['accounts','card','purchases'].includes(options.through)) error('INVALID_INPUT');
  if(options.retryPendingPurchase1Once && (!options.apply || options.inspect || (options.through && options.through!=='purchases'))) error('INVALID_ARGUMENT');
  if(options.apply && (options.confirmBusinessId!==businessId || !text(options.journal))) error('CONFIRMATION_REQUIRED');
  if(options.apply && (!text(options.accountProduct)||!text(options.cardProduct)||!/^\d+$/.test(String(options.merchantId))||! /^[1-7]$/.test(String(options.withdrawalDay))||!won(options.limitAmount)||Number(options.limitAmount)<30000)) error('SELECTION_REQUIRED');
  return {businessId,runId,memberId:`${businessId}@apseogage.local`};
}
function sign(journal,key) {const {seal,...contents}=journal; return digest(key,JSON.stringify(contents));}
async function save(path,journal,key) {
  journal.seal=sign(journal,key);
  const temp=path+'.'+randomBytes(8).toString('hex')+'.tmp';
  try {await writeFile(temp,JSON.stringify(journal),{flag:'wx',mode:0o600}); await rename(temp,path);} finally {await unlink(temp).catch(()=>{});}
}
async function acquire(path) {
  await mkdir(dirname(path),{recursive:true});
  try {return await open(path+'.lock','wx',0o600);} catch {error('JOURNAL_LOCKED');}
}
export async function run(options,{env=process.env,transport=fetch,clock=()=>new Date()}={}) {
  const identity=parse(options);
  if(!options.apply && !options.inspect) return {mode:'DRY_RUN',memberId:identity.memberId,plan:stages,warning:'Weekly card billing may auto-debit the selected account on withdrawal weekday.'};
  const apiKey=env.SSAFY_FINANCE_API_KEY;
  if(!text(apiKey)) error('API_KEY_REQUIRED');
  const hmac=env.SSAFY_FINANCE_JOURNAL_HMAC_KEY;
  if(options.apply && !text(hmac)) error('JOURNAL_KEY_REQUIRED');
  const catalogs=new Set(['inquireDemandDepositList','inquireCreditCardList','inquireMerchantList']);
  const call=(path,name,body={},userKey)=>request(path,{Header:nowHeader(name,apiKey,catalogs.has(name)?undefined:userKey),...body},{transport});
  const member=async()=>{
    const result=await memberRequest('member/search',{apiKey,userId:identity.memberId},{transport});
    if(result===null) return null;
    const found=obj(result);
    if(found.userId!==identity.memberId || !text(found.userKey)) error('MEMBER_MISMATCH');
    return found.userKey;
  };
  if(options.inspect) {
    let userKey;
    userKey=await member();
    const accountProducts=list(await call('edu/demandDeposit/inquireDemandDepositList','inquireDemandDepositList',{},userKey));
    const cardProducts=list(await call('edu/creditCard/inquireCreditCardList','inquireCreditCardList',{},userKey));
    const merchants=list(await call('edu/creditCard/inquireMerchantList','inquireMerchantList',{},userKey));
    return {mode:'INSPECT',memberFound:userKey!==null,accountProducts:accountProducts.map(p=>({id:id(p.accountTypeUniqueNo)})),cardProducts:cardProducts.map(p=>({id:id(p.cardUniqueNo)})),merchants:merchants.map(p=>({id:id(p.merchantId)}))};
  }
  const path=resolve(options.journal), lock=await acquire(path);
  try {
    const selection={accountProduct:options.accountProduct,cardProduct:options.cardProduct,merchantId:String(options.merchantId),withdrawalDay:String(options.withdrawalDay),limitAmount:Number(options.limitAmount)};
    let journal;
    try {journal=JSON.parse(await readFile(path,'utf8'));} catch(e) {if(e.code!=='ENOENT') error('JOURNAL_INVALID'); journal={version:1,businessId:identity.businessId,runId:identity.runId,selection,startDay:seoulDay(clock()),stages:{}}; journal.seal=sign(journal,hmac); await writeFile(path,JSON.stringify(journal),{flag:'wx',mode:0o600}).catch(()=>error('JOURNAL_EXISTS'));}
    if(journal.version!==1||journal.businessId!==identity.businessId||journal.runId!==identity.runId||!isObject(journal.stages)||Object.keys(journal.stages).some(k=>!stages.includes(k))) error('JOURNAL_BINDING');
    if(journal.seal!==sign(journal,hmac)) error('JOURNAL_INTEGRITY');
    if(JSON.stringify(journal.selection)!==JSON.stringify(selection)) error('JOURNAL_BINDING');
    if(!/^\d{8}$/.test(journal.startDay??'')||journal.startDay>seoulDay(clock())) error('JOURNAL_INVALID');
    const pending=Object.entries(journal.stages).filter(([,v])=>v.status==='pending').map(([k])=>k);
    if(options.retryPendingPurchase1Once) {
      if(journal.recovery) error('RETRY_ALREADY_USED');
      if(pending.length!==1||pending[0]!=='purchase1'||journal.stages.purchase2||stages.slice(0,-2).some(k=>journal.stages[k]?.status!=='completed')) error('RETRY_NOT_ELIGIBLE');
    } else if(pending.length) error('PENDING_RECONCILIATION');
    if(Object.values(journal.stages).some(v=>v.status!=='completed'&&v.status!=='pending')) error('JOURNAL_INVALID');
    const stage=async(k,fn)=>{
      if(journal.stages[k]) return journal.stages[k];
      journal.stages[k]={status:'pending'}; await save(path,journal,hmac);
      const result=await fn();
      journal.stages[k]={status:'completed',...result}; await save(path,journal,hmac);
      return journal.stages[k];
    };
    // A missing member is distinguishable only by a provider search error; a failed search cannot authorize creation.
    let userKey=await member();
    if(userKey===null) {
      await stage('member',async()=>{
        const created=await memberRequest('member',{apiKey,userId:identity.memberId},{transport});
        if(created.userId!==identity.memberId) error('MEMBER_MISMATCH');
        userKey=created.userKey;
        return {fingerprint:fingerprint(hmac,'member',identity.memberId)};
      });
    } else await stage('member',async()=>({fingerprint:fingerprint(hmac,'member',identity.memberId)}));
    const product=list(await call('edu/demandDeposit/inquireDemandDepositList','inquireDemandDepositList',{},userKey));
    if(!product.some(v=>v.accountTypeUniqueNo===options.accountProduct)) error('ACCOUNT_PRODUCT_UNKNOWN');
    const cardProducts=list(await call('edu/creditCard/inquireCreditCardList','inquireCreditCardList',{},userKey));
    if(!cardProducts.some(v=>v.cardUniqueNo===options.cardProduct)) error('CARD_PRODUCT_UNKNOWN');
    const merchants=list(await call('edu/creditCard/inquireMerchantList','inquireMerchantList',{},userKey));
    if(!merchants.some(v=>String(v.merchantId)===String(options.merchantId))) error('MERCHANT_UNKNOWN');
    const accountInventory=()=>call('edu/demandDeposit/inquireDemandDepositAccountList','inquireDemandDepositAccountList',{},userKey).then(list);
    let accounts=await accountInventory();
    async function account(n) {
      const k=`account${n}`, existing=journal.stages[k];
      if(existing) {
        const matches=accounts.filter(v=>text(v.accountNo)&&fingerprint(hmac,'account',v.accountNo)===existing.fingerprint);
        if(matches.length!==1) error('INVENTORY_MISMATCH'); return matches[0].accountNo;
      }
      const before=new Set(accounts.map(v=>v.accountNo));
      const s=await stage(k,async()=>{
        const r=obj(await call('edu/demandDeposit/createDemandDepositAccount','createDemandDepositAccount',{accountTypeUniqueNo:options.accountProduct},userKey));
        const createdNo=id(r.accountNo);
        accounts=await accountInventory();
        const matches=accounts.filter(v=>v.accountNo===createdNo&&!before.has(v.accountNo));
        if(matches.length!==1) error('INVENTORY_MISMATCH');
        return {fingerprint:fingerprint(hmac,'account',createdNo)};
      });
      const matches=accounts.filter(v=>fingerprint(hmac,'account',String(v.accountNo))===s.fingerprint);
      if(matches.length!==1) error('INVENTORY_MISMATCH'); return matches[0].accountNo;
    }
    const a1=await account(1),a2=await account(2);
    async function movement(k,name,accountNo,amount) {
      await stage(k,async()=>{
        const r=obj(await call(`edu/demandDeposit/${name}`,name,{accountNo,transactionBalance:String(amount),transactionSummary:'교육용 테스트 거래'},userKey));
        return {transactionId:id(r.transactionUniqueNo),amount};
      });
    }
    await movement('deposit1','updateDemandDepositAccountDeposit',a1,1000000);
    await movement('deposit2','updateDemandDepositAccountDeposit',a2,1000000);
    await movement('withdraw1','updateDemandDepositAccountWithdrawal',a1,10000);
    const day=seoulDay(clock());
    for(const [accountNo,keys] of [[a1,['deposit1','withdraw1']],[a2,['deposit2']]]) {
      const rec=obj(await call('edu/demandDeposit/inquireTransactionHistoryList','inquireTransactionHistoryList',{accountNo,startDate:journal.startDay,endDate:day,transactionType:'A',orderByType:'DESC'},userKey));
      const entries=list(rec.list);
      if(!won(rec.totalCount)||Number(rec.totalCount)!==entries.length) error('READBACK_MISMATCH');
      for(const k of keys) if(entries.filter(v=>String(v.transactionUniqueNo)===journal.stages[k].transactionId && Number(v.transactionBalance)===journal.stages[k].amount).length!==1) error('READBACK_MISMATCH');
    }
    if(options.through==='accounts') return {mode:'APPLIED_ACCOUNTS',accounts:2,accountTransactions:3,warning:'Account transactions are current only; no historical dates were fabricated.'};
    let cards=list(await call('edu/creditCard/inquireSignUpCreditCardList','inquireSignUpCreditCardList',{},userKey));
    let card;
    if(journal.stages.card) {
      const matches=cards.filter(v=>text(v.cardNo)&&fingerprint(hmac,'card',v.cardNo)===journal.stages.card.fingerprint);
      if(matches.length!==1) error('INVENTORY_MISMATCH'); card=matches[0];
    } else {
      const before=new Set(cards.map(v=>v.cardNo));
      const s=await stage('card',async()=>{
        const r=obj(await call('edu/creditCard/createCreditCard','createCreditCard',{cardUniqueNo:options.cardProduct,withdrawalAccountNo:a1,withdrawalDate:String(options.withdrawalDay),limitAmount:String(options.limitAmount)},userKey));
        const createdNo=id(r.cardNo);
        cards=list(await call('edu/creditCard/inquireSignUpCreditCardList','inquireSignUpCreditCardList',{},userKey));
        const matches=cards.filter(v=>v.cardNo===createdNo&&!before.has(v.cardNo));
        if(matches.length!==1||matches[0].withdrawalAccountNo!==a1||matches[0].cardUniqueNo!==options.cardProduct||!text(matches[0].cvc)) error('INVENTORY_MISMATCH');
        return {fingerprint:fingerprint(hmac,'card',createdNo)};
      });
      const matches=cards.filter(v=>fingerprint(hmac,'card',String(v.cardNo))===s.fingerprint);
      if(matches.length!==1) error('INVENTORY_MISMATCH'); card=matches[0];
    }
    if(card.withdrawalAccountNo!==a1||card.cardUniqueNo!==options.cardProduct||!text(card.cvc)) error('INVENTORY_MISMATCH');
    if(options.through==='card') return {mode:'APPLIED_CARD',accounts:2,cardCount:1,withdrawalWeekday:options.withdrawalDay,limitAmount:Number(options.limitAmount),warning:'Weekly provider billing may automatically debit the selected account; no purchases were created.'};
    if(options.retryPendingPurchase1Once) {
      const ledger=obj(await call('edu/creditCard/inquireCreditCardTransactionList','inquireCreditCardTransactionList',{cardNo:card.cardNo,cvc:card.cvc,startDate:journal.startDay,endDate:seoulDay(clock())},userKey));
      const entries=ledger.transactionList===undefined&&Object.keys(ledger).length===0?[]:list(ledger.transactionList);
      if(entries.length!==0) error('RETRY_LEDGER_NOT_EMPTY');
      journal.recovery={kind:'purchase1-single-retry',attempts:1,originalPending:{...journal.stages.purchase1},checkedStartDay:journal.startDay,checkedEndDay:seoulDay(clock())};
      await save(path,journal,hmac);
    }
    for(const [k,amount] of [['purchase1',12000],['purchase2',18000]]) {
      if(options.retryPendingPurchase1Once && k==='purchase2') break;
      if(options.retryPendingPurchase1Once && k==='purchase1') {
        const r=obj(await call('edu/creditCard/createCreditCardTransaction','createCreditCardTransaction',{cardNo:card.cardNo,cvc:card.cvc,merchantId:String(options.merchantId),paymentBalance:String(amount)},userKey));
        journal.stages.purchase1={status:'completed',transactionId:id(r.transactionUniqueNo),amount}; await save(path,journal,hmac);
        continue;
      }
      await stage(k,async()=>{
        const r=obj(await call('edu/creditCard/createCreditCardTransaction','createCreditCardTransaction',{cardNo:card.cardNo,cvc:card.cvc,merchantId:String(options.merchantId),paymentBalance:String(amount)},userKey));
        return {transactionId:id(r.transactionUniqueNo),amount};
      });
    }
    const today=seoulDay(clock());
    const cardTx=obj(await call('edu/creditCard/inquireCreditCardTransactionList','inquireCreditCardTransactionList',{cardNo:card.cardNo,cvc:card.cvc,startDate:journal.startDay,endDate:today},userKey));
    const transactions=list(cardTx.transactionList);
    for(const [k,amount] of (options.retryPendingPurchase1Once?[['purchase1',12000]]:[['purchase1',12000],['purchase2',18000]])) if(transactions.filter(v=>String(v.transactionUniqueNo)===journal.stages[k].transactionId&&Number(v.transactionBalance)===amount).length!==1) error('READBACK_MISMATCH');
    if(options.retryPendingPurchase1Once) return {mode:'RETRIED_PURCHASE1',purchasesVerified:1,purchaseAmount:12000,warning:'One authorized retry was consumed; purchase2 was not attempted.'};
    return {mode:'APPLIED',accounts:2,cardCount:1,purchases:2,purchaseAmount:30000,withdrawalWeekday:options.withdrawalDay,limitAmount:Number(options.limitAmount),warning:'Weekly provider billing may automatically debit the selected account; no historical transactions were fabricated.'};
  } finally {await lock.close(); await unlink(path+'.lock').catch(()=>{});}
}
function args(argv) {
  const result={}; const names={'business-id':'businessId','run-id':'runId','confirm-business-id':'confirmBusinessId','journal':'journal','account-product':'accountProduct','card-product':'cardProduct','merchant-id':'merchantId','withdrawal-day':'withdrawalDay','limit-amount':'limitAmount','through':'through'};
  for(let i=0;i<argv.length;i++) {const name=argv[i].replace(/^--/,''); if(name==='apply'||name==='inspect'||name==='retry-pending-purchase1-once') result[name==='retry-pending-purchase1-once'?'retryPendingPurchase1Once':name]=true; else if(names[name] && i+1<argv.length) result[names[name]]=argv[++i]; else error('INVALID_ARGUMENT');}
  if(result.apply&&result.inspect) error('INVALID_ARGUMENT'); return result;
}
if(process.argv[1] && import.meta.url===pathToFileURL(resolve(process.argv[1])).href) {
  try {console.log(JSON.stringify(await run(args(process.argv.slice(2)))));} catch(e) {const code=e.message; console.error(['INVALID_INPUT','INVALID_ARGUMENT','CONFIRMATION_REQUIRED','SELECTION_REQUIRED','API_KEY_REQUIRED','JOURNAL_KEY_REQUIRED','JOURNAL_LOCKED','JOURNAL_INVALID','JOURNAL_EXISTS','JOURNAL_BINDING','JOURNAL_INTEGRITY','PENDING_RECONCILIATION','RETRY_ALREADY_USED','RETRY_NOT_ELIGIBLE','RETRY_LEDGER_NOT_EMPTY','UPSTREAM_TRANSPORT','UPSTREAM_ENVELOPE','UPSTREAM_STRUCTURE','PROVIDER_KEY_INVALID','MEMBER_MISMATCH','ACCOUNT_PRODUCT_UNKNOWN','CARD_PRODUCT_UNKNOWN','MERCHANT_UNKNOWN','INVENTORY_MISMATCH','READBACK_MISMATCH'].includes(code)||/^UPSTREAM_HTTP(?:_[1-5][0-9]{2})?(?:_[EHQ][0-9]{4})?$/.test(code)||/^UPSTREAM_RESPONSE_[EHQ][0-9]{4}$/.test(code)?code:'PROVISION_FAILED');process.exitCode=1;}
}
