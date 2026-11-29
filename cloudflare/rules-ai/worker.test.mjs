import {test,beforeEach} from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {createHash,generateKeyPairSync,sign,randomUUID} from 'node:crypto';
import worker,{validate,verify,retrieve,parseAnswer,field,decode,ask} from './worker.mjs';
const bundle=JSON.parse(readFileSync(new URL('./reglas-oficiales.json',import.meta.url)));
const corpus=JSON.parse(bundle.payload).chunks;
const pair=generateKeyPairSync('rsa',{modulusLength:2048});
const jwk=pair.publicKey.export({format:'jwk'});jwk.kid='test';
const now=Math.floor(Date.now()/1000);
function jwt(changes={}) {
  const header=Buffer.from(JSON.stringify({alg:'RS256',kid:'test'})).toString('base64url');
  const claims={aud:'inkshare-7527e',iss:'https://securetoken.google.com/inkshare-7527e',sub:'admin',exp:now+3600,iat:now,auth_time:now,firebase:{sign_in_provider:'google.com'},...changes};
  const unsigned=header+'.'+Buffer.from(JSON.stringify(claims)).toString('base64url');
  return unsigned+'.'+sign('RSA-SHA256',Buffer.from(unsigned),pair.privateKey).toString('base64url');
}
test('JWT verifies signature, issuer, audience, expiry and Google provider',async()=>{
  assert.equal(await verify(jwt(),{keys:[jwk]}),'admin');
  for(const changes of [{aud:'other'},{iss:'other'},{exp:now-1},{firebase:{sign_in_provider:'anonymous'}}])await assert.rejects(verify(jwt(changes),{keys:[jwk]}));
  await assert.rejects(verify(jwt(),{keys:[]}));
  const parts=jwt().split('.');parts[1]=Buffer.from(JSON.stringify({sub:'admin'})).toString('base64url');
  await assert.rejects(verify(parts.join('.'),{keys:[jwk]}));
});
test('validates bounded input and concrete format',()=>{
  assert.equal(validate({question:' hola ',format:'GENERAL',requestId:randomUUID()}).question,'hola');
  for(const x of [{question:'x'.repeat(501),format:'GENERAL'},{question:'x',format:'ALL'},{question:''}])assert.throws(()=>validate({...x,requestId:randomUUID()}));
});
test('official corpus has intact hash and retrieves format rules in Spanish',()=>{
  assert.equal(createHash('sha256').update(bundle.payload).digest('hex'),bundle.version);
  assert.ok(retrieve(corpus,'Cuantos puntos necesito para ganar en Coconut','COCONUT').some(c=>c.id.startsWith('coconut')));
  assert.ok(retrieve(corpus,'Cuantos puntos necesito para ganar en Pack Rush','PACK_RUSH').some(c=>c.id.startsWith('packrush')));
  assert.ok(retrieve(corpus,'Puedo desafiar con un personaje recien jugado','GENERAL').some(c=>/dry|rush|challenge/i.test(c.text)));
  assert.ok(!retrieve(corpus,'Cuantos puntos necesito para ganar','STANDARD').some(c=>c.format==='COCONUT'));
});
test('rejects invented citations and hides reasoning',()=>{
  const sources=[{id:'a',title:'Rules',url:'https://files.disneylorcana.com/test.pdf',version:'1'}];
  const result=parseAnswer({choices:[{message:{content:JSON.stringify({answer:'Respuesta',sourceIds:['a']}),reasoning_content:'private'}}]},sources);
  assert.equal(result.answer,'Respuesta');assert.ok(!JSON.stringify(result).includes('private'));
  assert.throws(()=>parseAnswer({choices:[{message:{content:'{"answer":"inventada","sourceIds":["fake"]}'}}]},sources));
  assert.throws(()=>parseAnswer({choices:[{message:{content:'no json'}}]},sources));
});
const root='projects/inkshare-7527e/databases/(default)/documents';
let docs,revision,calls;
const env={FIREBASE_SERVICE_ACCOUNT:JSON.stringify({project_id:'inkshare-7527e',client_email:'test@example.com',private_key:pair.privateKey.export({type:'pkcs8',format:'pem'})}),AI:{run:async(_m,input)=>{
  calls++;const context=JSON.parse(input.messages[1].content);
  return {choices:[{message:{content:JSON.stringify({answer:'Respuesta de prueba',sourceIds:[context.sources[0].id]})}}]};
}}};
beforeEach(()=>{
  docs=new Map();revision=0;calls=0;
  docs.set(root+'/rulesKnowledge/current',{fields:field({version:bundle.version}).mapValue.fields,updateTime:'0'});
  docs.set(root+'/rulesKnowledgeVersions/'+bundle.version,{fields:field({payload:bundle.payload}).mapValue.fields,updateTime:'0'});
  globalThis.fetch=async(url,options={})=>{
    if(String(url).includes('oauth2.googleapis.com'))return Response.json({access_token:'test'});
    if(String(url).includes('/jwk/'))return Response.json({keys:[jwk]});
    const path=String(url).replace('https://firestore.googleapis.com/v1/','');
    if(path===root+':commit'){
      const writes=JSON.parse(options.body).writes;
      for(const w of writes){const old=docs.get(w.update.name),p=w.currentDocument;
        if(p && ((p.exists===false && old)||(p.updateTime && p.updateTime!==old?.updateTime)))return Response.json({},{status:409});
      }
      for(const w of writes)docs.set(w.update.name,{...w.update,updateTime:String(++revision)});
      return Response.json({});
    }
    return docs.has(path)?Response.json(docs.get(path)):Response.json({},{status:404});
  };
});
const input=()=>({question:'Cuantos puntos necesito para ganar en Coconut',format:'COCONUT',requestId:randomUUID()});
test('health never calls AI and missing authentication is denied',async()=>{
  assert.equal((await worker.fetch(new Request('https://example.com/'),env)).status,200);
  assert.equal((await worker.fetch(new Request('https://example.com/ask',{method:'POST'}),env)).status,401);
  assert.equal(calls,0);
});
test('ordinary Google user can ask through HTTP and cannot choose the quota owner',async()=>{
  const body={...input(),uid:'someone-else'};
  const response=await worker.fetch(new Request('https://example.com/ask',{method:'POST',headers:{Authorization:'Bearer '+jwt({sub:'alice'})},body:JSON.stringify(body)}),env);
  assert.equal(response.status,200);
  const day=new Date().toISOString().slice(0,10);
  assert.equal(decode({mapValue:{fields:docs.get(root+'/rulesAiQuota/'+day+'_alice').fields}}).count,1);
  assert.equal(docs.has(root+'/rulesAiQuota/'+day+'_someone-else'),false);
});
test('per-user quota rejects sixth attempt but permits a different user',async()=>{
  for(let i=0;i<5;i++)await ask(env,'alice',input());
  await assert.rejects(ask(env,'alice',input()),e=>e.status===429&&e.message.includes('tus 5'));
  await ask(env,'bob',input());
  assert.equal(calls,6);
});
test('parallel calls cannot exceed the personal quota or double count a request',async()=>{
  const day=new Date().toISOString().slice(0,10);
  docs.set(root+'/rulesAiQuota/'+day+'_alice',{fields:field({count:4}).mapValue.fields,updateTime:'seed'});
  const results=await Promise.allSettled([ask(env,'alice',input()),ask(env,'alice',input())]);
  assert.equal(results.filter(x=>x.status==='fulfilled').length,1);assert.equal(calls,1);
});
test('identical request IDs from different users produce separate answers',async()=>{
  const question=input();
  const a=await ask(env,'alice',question),b=await ask(env,'bob',question);
  assert.notEqual(a.answerId,b.answerId);
});
test('yesterday counts do not exhaust today quota',async()=>{
  const yesterday=new Date(Date.now()-86400000).toISOString().slice(0,10);
  docs.set(root+'/rulesAiQuota/'+yesterday+'_alice',{fields:field({count:5}).mapValue.fields,updateTime:'seed'});
  docs.set(root+'/rulesAiQuota/'+yesterday,{fields:field({count:20}).mapValue.fields,updateTime:'seed2'});
  await ask(env,'alice',input());assert.equal(calls,1);
});
test('same request returns saved answer without another inference',async()=>{
  const question=input();const first=await ask(env,'admin',question);
  assert.deepEqual(await ask(env,'admin',question),first);assert.equal(calls,1);
  const saved=decode({mapValue:{fields:docs.get(root+'/rulesAnswers/'+first.answerId).fields}});
  assert.equal(saved.reviewStatus,'pending');assert.equal(saved.origin,'ai');assert.ok(saved.sources.length);
});
test('atomic quota prevents parallel requests exceeding daily limit',async()=>{
  const day=new Date().toISOString().slice(0,10);
  docs.set(root+'/rulesAiQuota/'+day,{fields:field({count:19}).mapValue.fields,updateTime:'seed'});
  const results=await Promise.allSettled([ask(env,'admin',input()),ask(env,'admin',input())]);
  assert.equal(results.filter(x=>x.status==='fulfilled').length,1);assert.equal(calls,1);
  assert.equal(decode({mapValue:{fields:docs.get(root+'/rulesAiQuota/'+day).fields}}).count,20);
});
test('failed inference is not retried automatically and still consumes quota',async()=>{
  const question=input();const broken={...env,AI:{run:async()=>{calls++;throw Error('failure');}}};
  await assert.rejects(ask(broken,'admin',question));await assert.rejects(ask(env,'admin',question));assert.equal(calls,1);
});
