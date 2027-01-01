import test from 'node:test'
import assert from 'node:assert/strict'
import {DatabaseSync} from 'node:sqlite'
import {readFileSync} from 'node:fs'
import {probe} from './check.mjs'
import worker,{expire,sha} from './worker.mjs'
test('pair once, deny unpaired, resume exact bytes, deduplicate, limit and expire',async()=>{
 const sql=new DatabaseSync(':memory:')
 sql.exec(readFileSync(new URL('./schema.sql',import.meta.url),'utf8'))
 const DB={batch:async stmts=>Promise.all(stmts.map(s=>s.run())),prepare(s){
  const stmt=sql.prepare(s);let args=[]
  return {bind(...a){args=a.map(x=>x instanceof ArrayBuffer?new Uint8Array(x):x);return this},run(){return stmt.run(...args)},first(){return stmt.get(...args)}}
 }}
 const code='a'.repeat(24),key='e'.repeat(64)
 sql.prepare('insert into links(invitation,expires) values(?,unixepoch()+60)').run(await sha(code))
 const limiter={limit:()=>({success:true})}
 const call=(path,body,headers)=>worker.fetch(new Request('https://local.invalid'+path,{method:'POST',body,headers}),{DB,LIMIT:limiter,GLOBAL:limiter})
 const id=await probe(call,code,key)
 const parts=sql.prepare('select body from pieces order by seq').all()
 assert.equal(parts.length,2)
 assert.equal(await sha(Buffer.concat(parts.map(p=>p.body))),id)
 const body=JSON.stringify({parts:127,samples:1,started:'2026-01-01 00:00:00',gps:0,duration:0})
 assert.equal((await call('/begin',body,{authorization:'Bearer '+key,'Content-Length':String(body.length),'X-Drive':'b'.repeat(64)})).status,429)
 sql.exec('update drives set complete=unixepoch()-91*86400')
 await expire(DB)
 assert.equal(sql.prepare('select count(*) n from pieces').get().n,0)
 assert.equal(sql.prepare('select count(*) n from drives').get().n,1)
 sql.exec('update drives set complete=unixepoch()-181*86400')
 await expire(DB)
 assert.equal(sql.prepare('select count(*) n from drives').get().n,0)
})

test('owner-paired fuel receipts: consent boundary, exact id, dedup, revisions, limits and expiry',async()=>{
 const sql=new DatabaseSync(':memory:')
 sql.exec(readFileSync(new URL('./schema.sql',import.meta.url),'utf8'))
 const DB={batch:async stmts=>Promise.all(stmts.map(s=>s.run())),prepare(s){
  const stmt=sql.prepare(s);let args=[]
  return {bind(...a){args=a;return this},run(){return stmt.run(...args)},first(){return stmt.get(...args)}}
 }}
 const key='a'.repeat(64),other='b'.repeat(64),limiter={limit:()=>({success:true})}
 const call=(body,auth=key)=>worker.fetch(new Request('https://local.invalid/fuel',{method:'POST',
  body,headers:{'authorization':'Bearer '+auth,'Content-Length':String(Buffer.byteLength(body)),'Content-Type':'application/json'}}),
  {DB,LIMIT:limiter,GLOBAL:limiter})
 const at=Date.now()-10000
 const id=await sha('fuel-receipt-v1/'+at)
 const receipt={id,revision:0,at_ms:at,litres:25.1,full:true,odometer_km:42000,source:'pump'}
 const body=JSON.stringify(receipt)
 assert.equal((await call(body)).status,403)
 sql.prepare('insert into links(invitation,device,expires) values(?,?,unixepoch()+60)').run('c'.repeat(64),await sha(key))
 assert.equal((await call(body,other)).status,403)
 assert.equal((await call('{bad')).status,400)
 assert.equal((await call(JSON.stringify({...receipt,id:'d'.repeat(64)}))).status,400)
 assert.equal((await call(JSON.stringify({...receipt,gps:[1,2]}))).status,400)
 assert.equal((await call(JSON.stringify({...receipt,paid_sar:null}))).status,400)
 const first=await call(body)
 assert.equal(first.status,200)
 assert.deepEqual(await first.json(),{id,revision:0,digest:await sha(body)})
 assert.equal((await call(body)).status,200)
 assert.equal(sql.prepare('select count(*) n from fuel_receipts').get().n,1)
 assert.equal((await call(JSON.stringify({...receipt,litres:30}))).status,409)
 const corrected=JSON.stringify({...receipt,revision:1,litres:25.2,paid_sar:58.71})
 assert.equal((await call(corrected)).status,200)
 assert.equal((await call(corrected)).status,200)
 assert.equal((await call(body)).status,409)
 assert.equal(sql.prepare('select count(*) n from latest_fuel_receipts').get().n,1)
 assert.equal(JSON.parse(sql.prepare('select receipt from latest_fuel_receipts').get().receipt).litres,25.2)
 const earlier=at-10000
 const second=JSON.stringify({id:await sha('fuel-receipt-v1/'+earlier),revision:0,at_ms:earlier,litres:26.4,full:true,odometer_km:41700})
 assert.equal((await call(second)).status,200)
 assert.equal(sql.prepare('select count(*) n from latest_fuel_receipts').get().n,2)
 // Existing identities retry successfully at capacity, but no new records are stored.
 const insert=sql.prepare("insert into fuel_receipts(device,id,revision,received,receipt) values(?,?,0,unixepoch(),'{}')")
 for(let i=0;i<297;i++)insert.run('synthetic','id'+i)
 const thirdAt=at-20000,third=JSON.stringify({...receipt,at_ms:thirdAt,id:await sha('fuel-receipt-v1/'+thirdAt)})
 assert.equal((await call(third)).status,429)
 assert.equal((await call(corrected)).status,200)
 sql.exec('update fuel_receipts set received=unixepoch()-181*86400')
 await expire(DB)
 assert.equal(sql.prepare('select count(*) n from fuel_receipts').get().n,0)
})

test('additive fuel migration preserves the old archive schema and rows',()=>{
 const sql=new DatabaseSync(':memory:')
 const original=readFileSync(new URL('./schema.sql',import.meta.url),'utf8').split('-- Opt-in owner-paired fuel receipts.')[0]
 sql.exec(original)
 sql.exec("INSERT INTO links VALUES('a','b',1); INSERT INTO drives VALUES('b','d',10,1,'2026-01-01 00:00:00',1,0,1,NULL,NULL,NULL,NULL,10); INSERT INTO pieces VALUES('b','d',0,'hash',X'01')")
 const migration=readFileSync(new URL('./migrations/001_fuel_receipts.sql',import.meta.url),'utf8')
 sql.exec(migration);sql.exec(migration)
 assert.equal(sql.prepare('SELECT count(*) n FROM links').get().n,1)
 assert.equal(sql.prepare('SELECT count(*) n FROM drives').get().n,1)
 assert.equal(sql.prepare('SELECT count(*) n FROM pieces').get().n,1)
 assert.equal(sql.prepare('SELECT count(*) n FROM latest_fuel_receipts').get().n,0)
})
