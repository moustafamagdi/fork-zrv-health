// Generate a Cloudflare CLI 0.15 prebuilt module, in a separate deployment directory.
import {mkdirSync,copyFileSync,writeFileSync} from 'node:fs'
const [mode,id]=process.argv.slice(2)
if(!['stage','prod'].includes(mode)||!/^([a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12})$/.test(id))
 throw Error('expected stage or prod and dedicated database UUID')
const prod=mode==='prod'
const root='.cloudflare/output/v0',dir=root+'/workers/default'
mkdirSync(dir+'/bundle',{recursive:true})
copyFileSync(new URL('./worker.mjs',import.meta.url),dir+'/bundle/worker.mjs')
writeFileSync(root+'/config.json',JSON.stringify({buildContext:{isPreview:false}}))
const limiter=(namespace,limit)=>({type:'rate-limit',namespace,simple:{limit,period:60}})
writeFileSync(dir+'/worker.config.json',JSON.stringify({
 name:prod?'zrv-archive-302':'zrv-archive-stage',compatibilityDate:'2026-04-01',workersDev:true,previewUrls:false,
 ...(prod?{triggers:[{type:'scheduled',schedule:'39 3 * * *'}]}:{}),
 manifest:{type:'partial',modules:{},mainModule:'worker.mjs'},
 env:{DB:{type:'d1',id},LIMIT:limiter(prod?'302201':'302101',24),GLOBAL:limiter(prod?'302202':'302102',60)}
}))
