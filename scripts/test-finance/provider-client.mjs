const ROOT = 'https://finopenapi.ssafy.io/ssafy/api/v1/';
const PATHS = new Set([
  'member', 'member/search',
  ...['inquireDemandDepositList','createDemandDepositAccount','inquireDemandDepositAccountList','updateDemandDepositAccountDeposit','updateDemandDepositAccountWithdrawal','inquireTransactionHistoryList'].map(s=>`edu/demandDeposit/${s}`),
  ...['inquireCreditCardList','createCreditCard','inquireMerchantList','inquireSignUpCreditCardList','createCreditCardTransaction','inquireCreditCardTransactionList'].map(s=>`edu/creditCard/${s}`),
]);
export function endpoint(path) {
  if (!PATHS.has(path)) throw Error('ENDPOINT_DENIED');
  return ROOT + path;
}
function codeOf(value) {return typeof value==='string' && /^(?:E|H|Q)[0-9]{4}$/.test(value)?value:null;}
function statusOf(value) {return Number.isInteger(value)&&value>=100&&value<=599?value:null;}
export async function request(path, body, {transport=fetch}={}) {
  const url=endpoint(path);
  let response, data;
  try {response=await transport(url,{method:'POST',headers:{'content-type':'application/json'},body:JSON.stringify(body),redirect:'error',signal:AbortSignal.timeout(10000)});}
  catch {throw Error('UPSTREAM_TRANSPORT');}
  try {data=await response.json();} catch {data=null;}
  if(!response.ok) {
    const status=statusOf(response.status), code=codeOf(data?.responseCode??data?.Header?.responseCode);
    throw Error('UPSTREAM_HTTP'+(status?'_'+status:'')+(code?'_'+code:''));
  }
  const code=codeOf(data?.Header?.responseCode);
  if(code && code!=='H0000') throw Error('UPSTREAM_RESPONSE_'+code);
  if (!data || typeof data!=='object' || !data.Header || code!=='H0000' || !('REC' in data)) throw Error('UPSTREAM_ENVELOPE');
  return data.REC;
}
export async function memberRequest(path, body, {transport=fetch}={}) {
  const url=endpoint(path);
  let response,data;
  try { response=await transport(url,{method:'POST',headers:{'content-type':'application/json'},body:JSON.stringify(body),redirect:'error',signal:AbortSignal.timeout(10000)}); data=await response.json(); }
  catch {throw Error('UPSTREAM_TRANSPORT');}
  if(path==='member/search' && response.status===400 && data?.responseCode==='E4003') return null;
  if(data?.responseCode==='E4004') throw Error('PROVIDER_KEY_INVALID');
  if(!response.ok) throw Error('UPSTREAM_HTTP');
  if(!isMember(data)) throw Error('UPSTREAM_STRUCTURE');
  return data;
}
function isMember(data) {return data && typeof data==='object' && typeof data.userId==='string' && typeof data.userKey==='string' && data.userKey.length>0;}
