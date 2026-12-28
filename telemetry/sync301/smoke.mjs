import {randomBytes} from 'node:crypto'
import {deviceId} from './worker.mjs'
import assert from 'node:assert/strict'
const name=process.argv[2]
assert(['zrv-sync-stage','zrv-sync-301'].includes(name))
const token=randomBytes(32).toString('hex'), id=await deviceId(token)
const event=randomBytes(32).toString('hex')
async function send(key=token,values={distance:1.25,idle_s:20}){
 const r=await fetch('https://'+name+'.moustafa-magdi.workers.dev/v3/trip',{
  method:'POST',redirect:'error',headers:{authorization:'Bearer '+key,'X-Installation':id,'content-type':'application/json'},
  body:JSON.stringify({day:20000,event,values})
 })
 console.log('HTTP',r.status)
 return r
}
assert.equal((await send('0'.repeat(64))).status,401)
assert.equal((await send(token,{distance:1,lat:1})).status,400)
for(const stored of [true,false]){
 const r=await send()
 assert.equal(r.status,200)
 assert.deepEqual(await r.json(),{event,stored})
}
assert.equal((await send(token,{distance:9})).status,409)
console.log('Synthetic write, replay and conflict verified')
