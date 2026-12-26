import {test} from 'node:test'
import assert from 'node:assert/strict'
import {DatabaseSync} from 'node:sqlite'
import {readFileSync} from 'node:fs'
import {createHash} from 'node:crypto'
import worker from './worker.js'
const sql=file=>readFileSync(new URL(file,import.meta.url),'utf8')
const schema=sql('schema.sql')
const info={install_id:'install_001',session_id:'session_001'}
const secret='fixture_key_012345678901234567890123456789'
const keys=JSON.stringify({[info.install_id]:createHash('sha256').update(secret).digest('hex')})
const when='2026-01-01T00:00:00Z'
const rpm={ts:when,pid:'0C',value:810}
function fixture(db){
  const DB={
    prepare(query){
      return {bind(...args){
        const stmt=db.prepare(query)
        return {first:()=>stmt.get(...args),all:()=>({results:stmt.all(...args)}),run:()=>stmt.run(...args)}
      }}
    },
    batch(statements){
      db.exec('BEGIN')
      try {
        const result=statements.map(stmt=>stmt.all())
        db.exec('COMMIT')
        return result
      }catch(error){db.exec('ROLLBACK');throw error}
    }
  }
  return async(path,body,token=secret,allow=true)=>worker.fetch(new Request('https://offline.invalid/v1/'+path,{
    method:'POST',headers:{authorization:'Bearer '+token},body:JSON.stringify({...info,...body})}),{DB,INGEST_KEY_HASHES:keys,INGEST_RATE_LIMITER:{limit:async()=>({success:allow})}})
}
test('concurrent, reordered and legacy retries count committed events only',async()=>{
  const db=new DatabaseSync(':memory:')
  db.exec(schema)
  db.exec(schema)
  const post=fixture(db)
  assert.equal((await post('sessions',{schema_version:2})).status,201)
  const send=async(...readings)=>(await post('readings',{readings})).json()
  assert.equal((await post('sessions',{schema_version:2,context:{supported_pids:['0C'],settings:{mph:false},start:{rpm:810}}})).status,201)
  for(const [kind,unit] of [['trip','km'],['user_fuel','L'],['user_maintenance','SAR'],['dtc','count']]){
    assert.equal((await post('readings',{readings:[{...rpm,kind,unit,value:'invalid'}]})).status,400)
  }
  const a={...rpm,event_id:'sample_01'}, b={...rpm,event_id:'sample_02'}
  const results=await Promise.all([send(a,b),send(b,a),send(b)])
  assert.equal(results.reduce((n,r)=>n+r.stored,0),2)
  assert.equal(results[1].inserted,2)
  const legacy=await Promise.all([send(rpm),send(rpm)])
  assert.equal(legacy[0].stored+legacy[1].stored,1)
  assert.equal(db.prepare('SELECT count(*) n FROM readings').get().n,3)
  assert.equal(db.prepare('SELECT sum(n) n FROM reading_counts').get().n,3)
  db.exec("DELETE FROM readings WHERE event_id='sample_02'")
  assert.equal(db.prepare('SELECT sum(n) n FROM reading_counts').get().n,2)
  db.close()
})
test('reject unapproved fields and drop old adapter names',async()=>{
  const db=new DatabaseSync(':memory:')
  db.exec(schema)
  const post=fixture(db)
  for(const body of [{context:{start:{latitude:1}}},{inference:{note:'private'}},{schema_version:3},{context:{demo:true}},{context:{start:{rpm:"x"}}},{context:{supported_pids:[{}]}}])
    assert.equal((await post('sessions',body)).status,400)
  assert.equal((await post('sessions',{adapter:'personal',context:{adapter:'personal'}})).status,201)
  assert.ok(!JSON.stringify(db.prepare('SELECT * FROM sessions').get()).includes('personal'))
  assert.equal((await post('readings',{readings:[{...rpm,note:'x'}]})).status,400)
  db.close()
})
test('upgrade starting with either historical schema, backfill exactly once',()=>{
  for(const expanded of [true,false]){
    const db=new DatabaseSync(':memory:')
    db.exec(schema.split('CREATE TABLE IF NOT EXISTS reading_counts')[0]
      .replace(', event_id TEXT','')
      .replace(expanded?'__none__':', kind TEXT, duration_s REAL, context_json TEXT','')
      .replace(expanded?'__none__':', kind TEXT, label TEXT, decoded TEXT',''))
    db.exec("INSERT INTO installs(install_id,created_at) VALUES('old','t'); INSERT INTO sessions(session_id,install_id,started_at) VALUES('s','old','t'); INSERT INTO readings(session_id,install_id,ts,pid) VALUES('s','old','t','05')")
    if(!expanded) db.exec(sql('migrations/001-expand.sql'))
    db.exec(sql('migrations/002-events.sql'))
    db.exec(schema)
    assert.equal(db.prepare('SELECT sum(n) n FROM reading_counts').get().n,1)
    db.close()
  }
})

test('credential is installation-scoped, limiter fails closed and unreviewed bytes are removed',async()=>{
  const db=new DatabaseSync(':memory:')
  db.exec(schema)
  const post=fixture(db)
  assert.equal((await post('sessions',{},'incorrect')).status,401)
  assert.equal((await post('sessions',{install_id:'another_install'})).status,401)
  assert.equal((await post('sessions',{},secret,false)).status,429)
  assert.equal(db.prepare('SELECT count(*) n FROM sessions').get().n,0)
  assert.equal((await post('sessions',{})).status,201)
  assert.equal((await post('readings',{readings:[{...rpm,raw_hex:'sensitive bytes',decoded:'private text'}]})).status,201)
  const row=db.prepare('SELECT raw_hex,decoded FROM readings').get()
  assert.equal(row.raw_hex,null)
  assert.equal(row.decoded,null)
  db.close()
})
