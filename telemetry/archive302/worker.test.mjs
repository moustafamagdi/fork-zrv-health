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
