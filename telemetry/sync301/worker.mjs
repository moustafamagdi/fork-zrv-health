// Append-only per-install capability. No list, read or overwrite API.
const max = {distance:50000,driving_s:1000000,connected_s:1000000,idle_s:1000000,
 top_speed:500,avg_speed:500,fuel:5000,fuel_idle:5000,hot_s:1000000,cvt_s:1000000,
 cvt_hot_s:1000000,cvt_vhot_s:1000000}
const reply=(status,data={})=>Response.json(data,{status,headers:{"cache-control":"no-store"}})
export async function deviceId(token){
 const bytes=await crypto.subtle.digest("SHA-256",new TextEncoder().encode(token))
 return Array.from(new Uint8Array(bytes),n=>n.toString(16).padStart(2,"0")).join("")
}
const purge=db=>db.prepare("DELETE FROM summaries WHERE received < unixepoch()-2592000").run()
export default {
 async scheduled(_,env){await purge(env.DB)},
 async fetch(req,env){
  try{
   if(req.method!=="POST"||new URL(req.url).pathname!=="/v3/trip")return reply(404)
   const token=/^Bearer ([a-f0-9]{64})$/.exec(req.headers.get("Authorization")||"")?.[1]
   if(!token)return reply(401)
   const device=await deviceId(token)
   if(device!==req.headers.get("X-Installation"))return reply(401)
   if(!(await env.LIMIT.limit({key:device})).success ||
      !(await env.GLOBAL.limit({key:"total"})).success)return reply(429)
   if(req.headers.get("content-type")!=="application/json")return reply(415)
   const length=Number(req.headers.get("content-length"))
   if(!length||length>2048||req.headers.has("content-encoding"))return reply(413)
   const data=await req.json().catch(()=>null)
   if(!data||Object.keys(data).sort().join()!=="day,event,values"||
      typeof data.event!=="string"||!/^[a-f0-9]{64}$/.test(data.event)||
      !Number.isInteger(data.day)||data.day<16000||data.day>Math.floor(Date.now()/86400000)+1||
      typeof data.values?.distance!=="number")return reply(400)
   const values={}
   for(const key of Object.keys(data.values).sort()){
    const v=data.values[key]
    if(!Object.hasOwn(max,key)||!Number.isFinite(v)||v<0||v>max[key])return reply(400)
    values[key]=v
   }
   const summary=JSON.stringify([data.day,values])
   // Atomic global daily bound, even with multiple PoPs or new identities.
   const result=await env.DB.prepare(`INSERT OR IGNORE INTO summaries(device,event,received,summary)
     SELECT ?,?,unixepoch(),? WHERE
     (SELECT count(*) FROM summaries WHERE received>=unixepoch('now','start of day'))<300`)
     .bind(device,data.event,summary).run()
   const stored=result.meta.changes===1
   if(!stored){
    const prior=await env.DB.prepare("SELECT summary FROM summaries WHERE device=? AND event=?").bind(device,data.event).first()
    if(!prior)return reply(429)
    if(prior.summary!==summary)return reply(409)
   }
   return reply(200,{event:data.event,stored})
  }catch{return reply(503)}
 }
}
