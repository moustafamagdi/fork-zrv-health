import test from 'node:test'
import assert from 'node:assert/strict'
import {DatabaseSync} from 'node:sqlite'
import {readFileSync} from 'node:fs'
import worker,{deviceId} from './worker.mjs'
test('installation isolation, retries, private fields, limits and expiry',async()=>{
 const sql=new DatabaseSync(':memory:')
 sql.exec(readFileSync(new URL('./schema.sql',import.meta.url),'utf8'))
 const DB={prepare(s){const stmt=sql.prepare(s);let args=[];return {bind(...a){args=a;return this},run(){return {meta:stmt.run(...args)}},first(){return stmt.get(...args)}}}}
 const limiter={limit:()=>({success:true})}
 const token='a'.repeat(64), device=await deviceId(token)
 const send=(values={distance:1},key=token,env={},event='f'.repeat(64))=>{
  const body=JSON.stringify({day:20000,event,values})
  return worker.fetch(new Request('https://test.invalid/v3/trip',{method:'POST',body,headers:{
   Authorization:'Bearer '+key,'X-Installation':device,'Content-Type':'application/json','Content-Length':String(body.length)
  }}),{DB,LIMIT:limiter,GLOBAL:limiter,...env})
 }
 assert.equal((await send(undefined,'b'.repeat(64))).status,401)
 assert.equal((await send({distance:1,vin:1})).status,400)
 assert.equal((await send(undefined,token,{LIMIT:null})).status,503)
 assert.equal((await send(undefined,token,{GLOBAL:{limit:()=>({success:false})}})).status,429)
 assert.equal((await (await send()).json()).stored,true)
 assert.equal((await (await send()).json()).stored,false)
 assert.equal((await send({distance:2})).status,409)
 assert.equal(sql.prepare('select count(*) n from summaries').get().n,1)
 for(let i=1;i<300;i++)sql.prepare("insert into summaries values('s',?,unixepoch(),'[]')").run(String(i))
 assert.equal((await send(undefined,token,{},'d'.repeat(64))).status,429)
 assert.equal((await send()).status,200)
 sql.exec("update summaries set received=1 where device='s'")
 await worker.scheduled(null,{DB})
 assert.equal(sql.prepare('select count(*) n from summaries').get().n,1)
})
