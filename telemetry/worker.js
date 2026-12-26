const MAX_BODY = 262144;
const ID_RE = /^[A-Za-z0-9_-]{8,64}$/;
const FORBIDDEN = ["vin","location","latitude","longitude","lat","lng","name","email","phone","plate"];

function json(obj, status=200){return new Response(JSON.stringify(obj),{status,headers:{"content-type":"application/json","cache-control":"no-store"}});}
function fields(o, keys){
  if(o == null) return true;
  const allowed = keys.split(" ");
  return clean(o) && Object.keys(o).every(k=>allowed.includes(k));
}
function clean(obj, depth=0){
  if(!obj || typeof obj !== "object" || Array.isArray(obj) || depth>4) return false;
  return Object.entries(obj).every(([key,value]) => {
    if(FORBIDDEN.includes(key.toLowerCase())) return false;
    if(Array.isArray(value)) return value.every(v=>v == null || typeof v !== "object" || clean(v,depth+1));
    return value == null || typeof value !== "object" || clean(value,depth+1);
  });
}
function typed(obj, numbers="", strings="", flags=""){
  return numbers.split(" ").every(k=>obj?.[k]==null || Number.isFinite(obj[k]))
    && strings.split(" ").every(k=>obj?.[k]==null || (typeof obj[k]==="string" && obj[k].length<=256))
    && flags.split(" ").every(k=>obj?.[k]==null || typeof obj[k]==="boolean");
}
function validContext(c,i){
  const instant = "coolant_c ambient_c rpm speed_kmh voltage_v";
  return fields(c,"kind duration_s start end protocol demo supported_pids settings adapter adapter_summary")
    && typed(c,"duration_s","kind protocol","demo")
    && typed(c?.start,instant) && typed(c?.end,instant)
    && typed(c?.settings,"","language pressure","mph fahrenheit faster_live_data auto_reconnect")
    && typed(i,"coolant_c ambient_c","","cold_start")
    && (c?.supported_pids==null || (Array.isArray(c.supported_pids) &&
        c.supported_pids.every(p=>typeof p==="string" && p.length<=16)))
    && fields(c?.start,instant) && fields(c?.end,instant)
    && fields(c?.settings,"language mph fahrenheit pressure faster_live_data auto_reconnect")
    && fields(i,"cold_start coolant_c ambient_c cvt_scores")
    && (i?.cvt_scores==null || (Array.isArray(i.cvt_scores) && i.cvt_scores.every(row=>row && typed(row,"value_c score","candidate reason") && fields(row,"candidate value_c score reason"))))
    && c?.demo !== true;
}
async function body(req){
  const text = await req.text();
  if(new TextEncoder().encode(text).length>MAX_BODY) throw new Error("too_large");
  return JSON.parse(text||"{}");
}

// ---- Owner dashboard (read-only; Cloudflare Access, token fallback) ----
const ACCESS_ISS = "https://throbbing-wood-185a.cloudflareaccess.com";
const ACCESS_AUD = "d98dde42a875376bddfe2e238ec9c67a18858c3e625c27ec506e1642781dc459";
const OWNER_EMAIL = "moustafa.magdi@gmail.com";
let accessKeys = null; let accessKeysAt = 0;
function b64url(s){ s=s.replace(/-/g,"+").replace(/_/g,"/"); while(s.length%4) s+="=";
  const bin=atob(s), out=new Uint8Array(bin.length); for(let i=0;i<bin.length;i++) out[i]=bin.charCodeAt(i); return out; }
async function accessAuthed(req){
  const jwt = req.headers.get("cf-access-jwt-assertion");
  if(!jwt) return false;
  try{
    const [h,p,sig] = jwt.split(".");
    const header = JSON.parse(new TextDecoder().decode(b64url(h)));
    const payload = JSON.parse(new TextDecoder().decode(b64url(p)));
    if(payload.iss !== ACCESS_ISS) return false;
    const auds = Array.isArray(payload.aud) ? payload.aud : [payload.aud];
    if(!auds.includes(ACCESS_AUD)) return false;
    if((payload.email||"").toLowerCase() !== OWNER_EMAIL) return false;
    if(!Number.isFinite(payload.exp) || payload.exp*1000 <= Date.now()) return false;
    if(!accessKeys || Date.now()-accessKeysAt > 3600000 || !accessKeys.some(k=>k.kid===header.kid)){
      const r = await fetch(ACCESS_ISS + "/cdn-cgi/access/certs");
      if(!r.ok) return false;
      accessKeys = (await r.json()).keys || [];
      accessKeysAt = Date.now();
    }
    const jwk = accessKeys.find(k=>k.kid===header.kid);
    if(!jwk) return false;
    const key = await crypto.subtle.importKey("jwk", jwk, {name:"RSASSA-PKCS1-v1_5",hash:"SHA-256"}, false, ["verify"]);
    return await crypto.subtle.verify("RSASSA-PKCS1-v1_5", key, b64url(sig),
      new TextEncoder().encode(h+"."+p));
  }catch(e){ return false; }
}
function tokenAuthed(req, env){
  const t = env.DASHBOARD_TOKEN;
  if(!t) return false;
  const given = req.headers.get("authorization")?.replace(/^Bearer\s+/i,"") || "";
  if(given.length !== t.length) return false;
  let diff = 0; for(let i=0;i<t.length;i++) diff |= given.charCodeAt(i) ^ t.charCodeAt(i);
  return diff === 0;
}
let statsCache = null; // {at, body} — dashboard stats cached 60s to avoid repeat scans
async function dashboard(req, env, url){
  if(!(await accessAuthed(req)) && !tokenAuthed(req, env)) return json({error:"unauthorized"},401);
  if(url.pathname === "/api/stats"){
    if(statsCache && Date.now()-statsCache.at < 60000)
      return new Response(statsCache.body,{headers:{"content-type":"application/json","cache-control":"no-store"}});
    const q = async (sql) => (await env.DB.prepare(sql).first()) || {};
    const installs = await q("SELECT COUNT(*) n FROM installs");
    const sessions = await q("SELECT COUNT(*) n, SUM(CASE WHEN cold_start=1 THEN 1 ELSE 0 END) cold, SUM(CASE WHEN cold_start=0 THEN 1 ELSE 0 END) warm FROM sessions");
    // Maintained counters (reading_counts) instead of scanning readings.
    const readings = await q("SELECT COALESCE(SUM(n),0) n FROM reading_counts");
    const perInstall = (await env.DB.prepare(
      "SELECT i.install_id, i.created_at, i.app_version, i.car_profile, COUNT(DISTINCT s.session_id) sessions, MAX(s.started_at) last_seen FROM installs i LEFT JOIN sessions s ON s.install_id=i.install_id GROUP BY i.install_id ORDER BY last_seen DESC LIMIT 200").all()).results;
    const recent = (await env.DB.prepare(
      "SELECT session_id, install_id, started_at, ended_at, kind, duration_s, cold_start, ambient_c, coolant_start_c, app_version, car_profile, adapter, inference_json, context_json FROM sessions ORDER BY started_at DESC LIMIT 100").all()).results;
    // Candidate confidence summary from inference_json
    const conf = {};
    for(const r of recent){ try{ const inf = JSON.parse(r.inference_json||"{}");
      for(const s of (inf.cvt_scores||[])){ conf[s.candidate] = conf[s.candidate]||{n:0,sum:0,wins:0};
        conf[s.candidate].n++; conf[s.candidate].sum += s.score||0; }
      const best = (inf.cvt_scores||[])[0]; if(best && conf[best.candidate]) conf[best.candidate].wins++;
    }catch(e){} }
    const kinds = (await env.DB.prepare(
      "SELECT kind, SUM(n) n, COUNT(DISTINCT pid) pids FROM reading_counts GROUP BY kind ORDER BY n DESC").all()).results;
    const pidCounts = (await env.DB.prepare(
      "SELECT pid, label, SUM(n) n FROM reading_counts GROUP BY pid, label ORDER BY n DESC LIMIT 200").all()).results;
    const out = {installs:installs.n||0, sessions:sessions.n||0, cold:sessions.cold||0, warm:sessions.warm||0,
      readings:readings.n||0, per_install:perInstall, recent_sessions:recent, candidate_confidence:conf,
      reading_kinds:kinds, pid_counts:pidCounts};
    statsCache = {at:Date.now(), body:JSON.stringify(out)};
    return json(out);
  }
  if(url.pathname === "/api/session" || url.pathname === "/api/readings"){
    const pid = url.searchParams.get("pid")||"";
    const kind = url.searchParams.get("kind")||"";
    let sess = null, where, binds;
    if(url.pathname === "/api/session"){
      const id = url.searchParams.get("id")||"";
      sess = await env.DB.prepare("SELECT * FROM sessions WHERE session_id=?").bind(id).first();
      if(!sess) return json({error:"not_found"},404);
      where = "session_id=?"; binds = [id];
    } else {
      const install = url.searchParams.get("install")||"";
      if(!install) return json({error:"install_required"},400);
      where = "install_id=?"; binds = [install];
    }
    if(pid){ where += " AND pid=?"; binds.push(pid); }
    if(kind){ where += " AND kind=?"; binds.push(kind); }
    const readings = (await env.DB.prepare(
      `SELECT session_id, ts, elapsed_s, pid, kind, label, value, unit, raw_hex, decoded FROM readings WHERE ${where} ORDER BY id LIMIT 5000`)
      .bind(...binds).all()).results;
    return json({session:sess, readings, count:readings.length});
  }
  if(url.pathname === "/dashboard"){
    return new Response(DASHBOARD_HTML, {headers:{"content-type":"text/html; charset=utf-8","cache-control":"no-store","referrer-policy":"no-referrer"}});
  }
  return json({error:"not_found"},404);
}
const DASHBOARD_HTML = `<!doctype html><html lang="ar" dir="rtl"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>ZR-V Health — لوحة المتابعة</title>
<style>body{font-family:system-ui,sans-serif;margin:16px;background:#111;color:#eee}table{border-collapse:collapse;width:100%;margin:12px 0}
td,th{border:1px solid #444;padding:6px;font-size:13px;text-align:right}.card{display:inline-block;background:#222;border-radius:10px;padding:12px 18px;margin:4px}
.card b{font-size:24px;display:block}button{background:#2563eb;color:#fff;border:0;border-radius:8px;padding:8px 14px;cursor:pointer}
input{background:#222;color:#eee;border:1px solid #444;border-radius:8px;padding:8px;width:320px}canvas{background:#1a1a1a;width:100%}</style></head>
<body><h2>ZR-V Health — قراءات المستخدمين</h2>
<div id="login"><input id="tok" type="password" placeholder="توكن الدخول"> <button onclick="save()">دخول</button></div>
<div id="app" style="display:none"><div id="cards"></div><h3>ثقة مرشحي حرارة CVT</h3><div id="conf"></div>
<h3>المستخدمون (تثبيتات مجهولة)</h3><div id="installs"></div><h3>آخر الجلسات</h3><div id="sessions"></div>
<h3>أنواع القراءات</h3><div id="kinds"></div><h3>القراءات حسب PID</h3><div id="pidcounts"></div><h3>تفاصيل جلسة</h3><input id="pidfilter" placeholder="فلتر PID (مثال 010C أو 222301)"> <input id="kindfilter" placeholder="فلتر النوع (ecu_address, trip, dtc…)"> <button onclick="detail(currentSession)">تطبيق الفلتر</button><canvas id="chart" height="220"></canvas><div id="detail"></div></div>
<script>
try { localStorage.removeItem('zrv_tok'); } catch (_) {}
let token = ''; let currentSession='';
function save(){ token=document.getElementById('tok').value.trim(); load(); }
async function api(p){ const r=await fetch(p,{headers:{authorization:'Bearer '+token}}); if(!r.ok) throw new Error(r.status); return r.json(); }
function tbl(rows,cols){ if(!rows.length) return '<p>لا بيانات بعد</p>';
  return '<table><tr>'+cols.map(c=>'<th>'+c[1]+'</th>').join('')+'</tr>'+
  rows.map(r=>'<tr>'+cols.map(c=>'<td>'+(c[2]?c[2](r):(r[c[0]]??'—'))+'</td>').join('')+'</tr>').join('')+'</table>'; }
async function load(){ try{ const d=await api('/api/stats');
  document.getElementById('login').style.display='none'; document.getElementById('app').style.display='block';
  document.getElementById('cards').innerHTML =
    [['مستخدمون',d.installs],['جلسات',d.sessions],['باردة',d.cold],['ساخنة',d.warm],['قراءات',d.readings]]
    .map(x=>'<span class="card"><b>'+x[1]+'</b>'+x[0]+'</span>').join('');
  const conf=Object.entries(d.candidate_confidence||{}).map(([k,v])=>({k,n:v.n,avg:v.n?(v.sum/v.n*100).toFixed(0)+'%':'—',wins:v.wins}));
  document.getElementById('conf').innerHTML=tbl(conf,[['k','المرشح'],['n','جلسات'],['avg','متوسط الثقة'],['wins','الأقرب']]);
  document.getElementById('installs').innerHTML=tbl(d.per_install,[['install_id','المعرف',r=>r.install_id.slice(0,8)+'…'],
    ['car_profile','العربية'],['app_version','النسخة'],['sessions','جلسات'],['last_seen','آخر ظهور']]);
  document.getElementById('kinds').innerHTML=tbl(d.reading_kinds||[],[['kind','النوع'],['n','قراءات'],['pids','PIDs مختلفة']]);
  document.getElementById('pidcounts').innerHTML=tbl(d.pid_counts||[],[['pid','PID'],['label','الاسم'],['n','عدد']]);
  document.getElementById('sessions').innerHTML=tbl(d.recent_sessions,[['started_at','الوقت'],['kind','النوع'],
    ['duration_s','المدة (ث)'],['adapter','الأدابتر'],
    ['cold_start','النوع',r=>r.cold_start==1?'باردة':r.cold_start==0?'ساخنة':'—'],
    ['coolant_start_c','حرارة المية'],['ambient_c','الجو'],
    ['session_id','',r=>'<button onclick="detail(\\''+r.session_id+'\\')">عرض</button>']]);
 }catch(e){ document.getElementById('login').style.display='block'; } }
async function detail(id){ if(!id) return; currentSession=id;
  const pf=document.getElementById('pidfilter').value.trim(); const kf=document.getElementById('kindfilter').value.trim();
  const d=await api('/api/session?id='+encodeURIComponent(id)+(pf?'&pid='+encodeURIComponent(pf):'')+(kf?'&kind='+encodeURIComponent(kf):''));
  document.getElementById('detail').innerHTML='<p>'+d.count+' قراءة</p>'+tbl(d.readings,[['ts','الوقت'],['elapsed_s','ث'],['pid','PID'],['kind','النوع'],['label','الاسم'],['value','القيمة'],['unit','الوحدة'],['decoded','المفكوك'],['raw_hex','الخام']]);
  draw(d.readings); }
function draw(rows){ const c=document.getElementById('chart'),x=c.getContext('2d'); c.width=c.clientWidth;
  const series={}; const want={'0105':'#f87171','0167':'#f87171','0146':'#60a5fa','cvt_r26_d23':'#34d399','cvt_r29_d26':'#fbbf24','cvt_obdb_b23':'#34d399','cvt_app_b26':'#fbbf24','010C':'#a78bfa','010D':'#e5e7eb'};
  rows.forEach((r,i)=>{ if(want[r.pid]&&r.value!=null){ (series[r.pid]=series[r.pid]||[]).push([i,r.value]); }});
  const all=Object.values(series).flat(); if(!all.length) return;
  const maxY=Math.max(...all.map(p=>p[1]))*1.1, maxX=Math.max(...all.map(p=>p[0]))||1;
  x.clearRect(0,0,c.width,c.height);
  for(const [pid,pts] of Object.entries(series)){ x.strokeStyle=want[pid]; x.beginPath();
    pts.forEach((p,i)=>{ const px=p[0]/maxX*(c.width-20)+10, py=c.height-10-p[1]/maxY*(c.height-30);
      i?x.lineTo(px,py):x.moveTo(px,py); }); x.stroke();
    x.fillStyle=want[pid]; x.fillText(pid,12,14+Object.keys(series).indexOf(pid)*14); } }
load();
</script></body></html>`;

// V3 staging contract: the owner provisions an installation-specific bearer credential
// out of band. Only its SHA-256 digest is in the Worker secret; IDs are never credentials.
// Fail closed if provisioning or the per-install request limiter is absent.
async function ingestAuth(req, env, id) {
  if (!ID_RE.test(id || "") || !env.INGEST_KEY_HASHES || !env.INGEST_RATE_LIMITER)
    return 401;
  const match = req.headers.get("authorization")?.match(/^Bearer ([A-Za-z0-9_-]{32,128})$/);
  if (!match) return 401;
  let expected;
  try { expected = JSON.parse(env.INGEST_KEY_HASHES)[id]; } catch (_) { return 401; }
  if (typeof expected !== "string" || !/^[a-f0-9]{64}$/.test(expected)) return 401;
  const bytes = new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(match[1])));
  const actual = Array.from(bytes, b => b.toString(16).padStart(2,"0")).join("");
  let diff = 0; for(let i=0;i<expected.length;i++) diff |= expected.charCodeAt(i)^actual.charCodeAt(i);
  if (diff !== 0) return 401;
  try {
    return (await env.INGEST_RATE_LIMITER.limit({key:id})).success ? 0 : 429;
  } catch (_) { return 503; }
}

export default {
  async fetch(req, env){
    const url = new URL(req.url);
    if(req.method==="GET" && url.pathname==="/health") return json({ok:true,service:"zrv-health-telemetry"});
    if(req.method==="GET" && (url.pathname==="/dashboard"||url.pathname.startsWith("/api/"))) return dashboard(req, env, url);
    if(req.method!=="POST") return json({error:"method_not_allowed"},405);
    let data;
    try{ data = await body(req); }catch(e){ return json({error:e.message==="too_large"?"payload_too_large":"invalid_json"},400); }
    if(!clean(data)) return json({error:"forbidden_field"},400);
    const status = await ingestAuth(req, env, data.install_id);
    if(status) return json({error:status===429?"rate_limited":status===503?"ingest_unavailable":"unauthorized"},status);
    const now = new Date().toISOString();
    if(url.pathname==="/v1/sessions"){
      const {install_id,session_id,started_at,ended_at,kind,duration_s,cold_start,ambient_c,coolant_start_c,app_version,car_profile,adapter,inference,context} = data;
      if(!ID_RE.test(install_id||"")||!ID_RE.test(session_id||"")) return json({error:"invalid_id"},400);
      if(!fields(data,"install_id session_id started_at ended_at kind duration_s cold_start ambient_c coolant_start_c app_version car_profile adapter inference context schema_version")
          || !typed(data,"duration_s ambient_c coolant_start_c","install_id session_id started_at ended_at kind app_version car_profile adapter","cold_start")
          || !validContext(context,inference) || (data.schema_version != null && data.schema_version !== 2))
        return json({error:"invalid_context"},400);
      if(context){ delete context.adapter; delete context.adapter_summary; }
      if([context,inference].some(obj=>obj && JSON.stringify(obj).length>8192))
        return json({error:"context_too_large"},400);
      await env.DB.prepare("INSERT OR IGNORE INTO installs(install_id,created_at,app_version,car_profile) VALUES(?,?,?,?)")
        .bind(install_id,now,app_version||null,car_profile||null).run();
      await env.DB.prepare(`INSERT INTO sessions(session_id,install_id,started_at,ended_at,kind,duration_s,cold_start,ambient_c,coolant_start_c,app_version,car_profile,adapter,inference_json,context_json)
        VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?)
        ON CONFLICT(session_id) DO UPDATE SET ended_at=excluded.ended_at,kind=excluded.kind,duration_s=excluded.duration_s,
          cold_start=excluded.cold_start,ambient_c=excluded.ambient_c,coolant_start_c=excluded.coolant_start_c,
          app_version=excluded.app_version,car_profile=excluded.car_profile,adapter=excluded.adapter,
          inference_json=excluded.inference_json,context_json=excluded.context_json WHERE sessions.install_id=excluded.install_id`)
        .bind(session_id,install_id,started_at||now,ended_at||null,
          typeof kind==="string"?kind.slice(0,32):null, typeof duration_s==="number"?duration_s:null,
          cold_start==null?null:(cold_start?1:0),
          typeof ambient_c==="number"?ambient_c:null, typeof coolant_start_c==="number"?coolant_start_c:null,
          app_version||null,car_profile||null,adapter ? 'OBD' : null,
          inference?JSON.stringify(inference).slice(0,8192):null,
          context?JSON.stringify(context).slice(0,8192):null).run();
      return json({ok:true,session_id},201);
    }
    if(url.pathname==="/v1/readings"){
      if(!fields(data,"install_id session_id readings replace")) return json({error:"invalid_fields"},400);
      const {install_id,session_id,readings} = data;
      if(!ID_RE.test(install_id||"")||!ID_RE.test(session_id||"")) return json({error:"invalid_id"},400);
      if(!Array.isArray(readings)||readings.length===0||readings.length>500) return json({error:"invalid_readings"},400);
      const sess = await env.DB.prepare("SELECT session_id FROM sessions WHERE session_id=? AND install_id=?").bind(session_id,install_id).first();
      if(!sess) return json({error:"unknown_session"},404);
      // A stable client event id distinguishes equal-valued samples. Legacy clients
      // use a single atomic conditional insert for the original natural key.
      const rows = [];
      for(const r of readings){
        if(!clean(r)||typeof r.pid!=="string"||r.pid.length>32) return json({error:"invalid_reading"},400);
        if(!fields(r,"event_id ts elapsed_s pid kind label value unit raw_hex decoded") ||
            (r.event_id != null && (typeof r.event_id !== "string" || !ID_RE.test(r.event_id))) ||
            !typed(r,"value elapsed_s") || typeof r.ts !== "string" || r.ts.length>40 ||
            ["kind","label","unit","raw_hex","decoded"].some(k=>r[k]!=null && typeof r[k]!=="string"))
          return json({error:"invalid_reading"},400);
        rows.push([r.event_id ?? null,r.ts,
          typeof r.elapsed_s==="number"?r.elapsed_s:null,r.pid,
          typeof r.kind==="string"?r.kind.slice(0,32):null,
          typeof r.label==="string"?r.label.slice(0,120):null,
          typeof r.value==="number"?r.value:null,
          typeof r.unit==="string"?r.unit.slice(0,16):null,
          // Never persist unreviewed ECU byte strings or free-form diagnostic text remotely.
          null, null]);
      }
      const columns = "session_id,install_id,event_id,ts,elapsed_s,pid,kind,label,value,unit,raw_hex,decoded";
      const modern = env.DB.prepare("INSERT INTO readings("+columns+") VALUES(?,?,?,?,?,?,?,?,?,?,?,?) ON CONFLICT DO NOTHING RETURNING id");
      const legacy = env.DB.prepare("INSERT INTO readings("+columns+") SELECT ?,?,?,?,?,?,?,?,?,?,?,? WHERE NOT EXISTS ("+
        "SELECT 1 FROM readings WHERE session_id=? AND event_id IS NULL AND ts=? AND elapsed_s IS ? AND pid=? AND kind IS ? AND label IS ? AND value IS ? AND unit IS ? AND raw_hex IS ? AND decoded IS ?) RETURNING id");
      const result = await env.DB.batch(rows.map(row=>row[0] == null
        ? legacy.bind(session_id,install_id,...row,session_id,...row.slice(1))
        : modern.bind(session_id,install_id,...row)));
      const stored = result.reduce((n,r)=>n+r.results.length,0);
      return json({ok:true,inserted:readings.length,stored},201);
    }
    return json({error:"not_found"},404);
  }
};
