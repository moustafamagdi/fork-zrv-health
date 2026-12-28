const reply=(status,data={})=>Response.json(data,{status,headers:{'Cache-Control':'no-store'}})
const hashPattern=/^[0-9a-f]{64}$/
export async function sha(input){
 const bytes=await crypto.subtle.digest('SHA-256',typeof input==='string'?new TextEncoder().encode(input):input)
 return Array.from(new Uint8Array(bytes),b=>b.toString(16).padStart(2,'0')).join('')
}
export async function expire(db){
 // Remove only this Worker's records. Retain the small manifest for an additional 90 days.
 await db.prepare('DELETE FROM pieces WHERE (device,id) IN (SELECT device,id FROM drives WHERE coalesce(complete,created)<unixepoch()-7776000)').run()
 await db.prepare('DELETE FROM drives WHERE coalesce(complete,created)<unixepoch()-15552000').run()
 await db.prepare('DELETE FROM links WHERE device IS NULL AND expires<unixepoch()').run()
}
export default {
 async scheduled(_,env){await expire(env.DB)},
 async fetch(req,env){
  try {
   const db=env.DB, path=new URL(req.url).pathname
   if(req.method!=='POST'||!['/pair','/begin','/part'].includes(path))return reply(404)
   const key=/^Bearer ([a-f0-9]{64})$/.exec(req.headers.get('Authorization')||'')?.[1]
   if(!key)return reply(401)
   const device=await sha(key)
   if(!(await env.LIMIT.limit({key:device})).success||!(await env.GLOBAL.limit({key:'all'})).success)return reply(429)
   const size=Number(req.headers.get('Content-Length'))
   if(!size||size>(path==='/part'?98304:1024)||req.headers.has('Content-Encoding'))return reply(413)
   if(path==='/pair'){
    const code=await req.text()
    if(!/^[a-f0-9]{24}$/.test(code))return reply(400)
    const digest=await sha(code)
    await db.prepare('UPDATE OR IGNORE links SET device=? WHERE invitation=? AND device IS NULL AND expires>=unixepoch()').bind(device,digest).run()
    const linked=await db.prepare('SELECT 1 ok FROM links WHERE device=? AND invitation=?').bind(device,digest).first()
    return linked?reply(200,{device}):reply(403)
   }
   if(!await db.prepare('SELECT 1 ok FROM links WHERE device=?').bind(device).first())return reply(403)
   const id=req.headers.get('X-Drive')||''
   if(!hashPattern.test(id))return reply(400)
   if(path==='/begin'){
    const m=await req.json().catch(()=>null)
    if(!m||typeof m.started!=='string'||!/^20\d\d-\d\d-\d\d \d\d:\d\d:\d\d(?:\.\d{1,3})?$/.test(m.started)||
      !Number.isInteger(m.parts)||m.parts<1||m.parts>128||!Number.isInteger(m.samples)||m.samples<1||m.samples>2000000||
      ![0,1].includes(m.gps)||!Number.isFinite(m.duration)||m.duration<0||m.duration>1000000||
      ![m.rpm,m.coolant,m.cvt,m.oil].every(v=>v==null||Number.isFinite(v)&&v>=-100&&v<=30000))return reply(400)
    // Reserve entire file atomically. Bound storage even if cleanup fails.
    const reserve=db.prepare(`INSERT OR IGNORE INTO drives(device,id,created,parts,started,samples,gps,duration,average_rpm,max_coolant,max_cvt,max_oil)
      SELECT ?,?,unixepoch(),?,?,?,?,?,?,?,?,? WHERE
      coalesce((SELECT sum(parts) FROM drives WHERE created>=unixepoch('now','start of day')),0)+?<=128 AND
      coalesce((SELECT sum(parts) FROM drives WHERE coalesce(complete,created)>=unixepoch()-7776000 OR
       EXISTS(SELECT 1 FROM pieces p WHERE p.device=drives.device AND p.id=drives.id)),0)+?<=2500`)
    await reserve.bind(device,id,m.parts,m.started,m.samples,m.gps,m.duration,m.rpm??null,m.coolant??null,m.cvt??null,m.oil??null,m.parts,m.parts).run()
    const row=await db.prepare(`SELECT parts,complete,coalesce(complete,created)<unixepoch()-7776000 expired,
     (SELECT count(*) FROM pieces WHERE device=? AND id=?) n FROM drives WHERE device=? AND id=?`).bind(device,id,device,id).first()
    if(!row)return reply(429)
    if(row.expired)return reply(410)
    if(row.parts!==m.parts)return reply(409)
    return reply(200,{id,next:row.n,complete:!!row.complete,received:row.complete})
   }
   const seq=Number(req.headers.get('X-Part')??-1)
   if(!Number.isInteger(seq)||seq<0||seq>=128)return reply(400)
   const body=await req.arrayBuffer()
   const digest=await sha(body)
   if(digest!==req.headers.get('X-Digest'))return reply(400)
   const put=db.prepare(`INSERT OR IGNORE INTO pieces(device,id,seq,digest,body)
    SELECT device,id,?,?,? FROM drives WHERE device=? AND id=? AND complete IS NULL
    AND created>=unixepoch()-7776000 AND parts>? AND (SELECT count(*) FROM pieces WHERE device=? AND id=?)=?`)
    .bind(seq,digest,body,device,id,seq,device,id,seq)
   const finish=db.prepare(`UPDATE drives SET complete=unixepoch() WHERE device=? AND id=? AND complete IS NULL AND parts=? AND
    (SELECT count(*) FROM pieces WHERE device=? AND id=?)=parts`).bind(device,id,seq+1,device,id)
   await db.batch([put,finish])
   const row=await db.prepare('SELECT digest,complete FROM pieces JOIN drives USING(device,id) WHERE device=? AND id=? AND seq=?').bind(device,id,seq).first()
   if(row?.digest!==digest)return reply(409)
   return reply(200,{id,seq,digest,complete:!!row.complete,received:row.complete})
  }catch{return reply(503)}
 }
}
