// Disposable loopback-only worker fixture; uses actual schema, worker and SQLite.
import http from 'node:http'
import {DatabaseSync} from 'node:sqlite'
import {readFileSync} from 'node:fs'
import worker,{expire,sha} from '../../telemetry/archive302/worker.mjs'
const sql=new DatabaseSync(':memory:')
sql.exec(readFileSync(new URL('../../telemetry/archive302/schema.sql',import.meta.url),'utf8'))
const DB={batch:async stmts=>Promise.all(stmts.map(s=>s.run())),prepare(s){
 const stmt=sql.prepare(s);let args=[]
 return {bind(...a){args=a.map(x=>x instanceof ArrayBuffer?new Uint8Array(x):x);return this},run(){return stmt.run(...args)},first(){return stmt.get(...args)}}
}}
const limiter={limit:()=>({success:true})},env={DB,LIMIT:limiter,GLOBAL:limiter}
sql.prepare('insert into links(invitation,expires) values(?,unixepoch()+3600)').run(await sha('a'.repeat(24)))
let mode='',requests=0,inFlight=false
const server=http.createServer(async(req,res)=>{
 try{
  const path=req.url
  if(path==='/test/status'){
   res.setHeader('Content-Type','application/json')
   return res.end(JSON.stringify({requests,inFlight,rows:sql.prepare('select revision,receipt from fuel_receipts order by id,revision').all().map(r=>({...r,receipt:JSON.parse(r.receipt)})),latest:sql.prepare('select count(*) n from latest_fuel_receipts').get().n}))
  }
  if(path==='/test/expire'){
   sql.exec('update fuel_receipts set received=unixepoch()-181*86400');await expire(DB);return res.end('{}')
  }
  if(path==='/test/drop'||path==='/test/hold'||path==='/test/ok'){
   mode=path.split('/').pop();return res.end('{}')
  }
  if(!['/pair','/fuel'].includes(path)){res.statusCode=404;return res.end('{}')}
  let chunks=[];for await(const chunk of req) chunks.push(chunk)
  const body=Buffer.concat(chunks)
  if(path==='/fuel')requests++
  const result=await worker.fetch(new Request('https://fixture.invalid'+path,{method:'POST',body,headers:req.headers}),env)
  const data=await result.text()
  if(path==='/fuel'&&mode==='drop'){mode='ok';res.statusCode=503;return res.end('{}')}
  if(path==='/fuel'&&mode==='hold'){mode='ok';inFlight=true;await new Promise(r=>setTimeout(r,2500));inFlight=false}
  res.statusCode=result.status;res.setHeader('Content-Type','application/json');res.end(data)
 }catch(e){console.error(e);res.statusCode=500;res.end('{}')}
})
server.listen(18883,'127.0.0.1',()=>console.log('Synthetic worker fixture ready'))
