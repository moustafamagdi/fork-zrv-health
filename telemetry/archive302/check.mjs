import assert from 'node:assert/strict'
import {randomBytes} from 'node:crypto'
import {gzipSync} from 'node:zlib'
import {sha} from './worker.mjs'

export async function probe(call,code,key=randomBytes(32).toString('hex')){
 const data=gzipSync("Time,Seconds,Engine RPM (rpm)\n2026-01-01 00:00:00.000,0,810\n")
 const id=await sha(data)
 const headers={authorization:'Bearer '+key,'X-Drive':id}
 async function post(path,body,expected,more={}) {
  const r=await call(path,body,{...headers,...more,'Content-Length':String(Buffer.byteLength(body))})
  assert.equal(r.status,expected,path+' returned '+r.status)
  return r.json()
 }
 const manifest=JSON.stringify({gps:0,samples:1,parts:2,started:'2026-01-01 00:00:00.000',duration:0,rpm:810})
 await post('/begin',manifest,403)
 await post('/pair',code,200)
 await post('/pair',code,403,{authorization:'Bearer '+'0'.repeat(64)})
 assert.equal((await post('/begin',manifest,200)).next,0)
 const part=async(i,expected)=>{
  const bytes=i?data.subarray(16):data.subarray(0,16)
  return post('/part',bytes,expected,{'X-Part':String(i),'X-Digest':await sha(bytes)})
 }
 await part(1,409)
 await part(0,200)
 await part(0,200)
 assert.equal((await post('/begin',manifest,200)).next,1)
 assert((await part(1,200)).complete)
 assert((await post('/begin',manifest,200)).complete)
 return id
}
