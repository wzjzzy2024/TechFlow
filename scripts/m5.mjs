import { randomUUID } from 'node:crypto'
import assert from 'node:assert/strict'

const base = 'http://127.0.0.1'
assert.equal((await fetch(base,{method:'HEAD'})).status,200)
async function api(path,token,body,code=0) {
  const headers = { 'Content-Type':'application/json' }
  if (token) headers.Authorization = 'Bearer '+token
  const r = await fetch(base+'/api/v1'+path,{method:body?'POST':'GET',headers,body:body ? JSON.stringify(body) : undefined})
  const json = await r.json()
  assert.equal(json.code,code,path+' '+json.message)
  return json.data
}
console.log('categories', (await api('/categories')).length)
assert((await api('/recommendations/articles')).length)
await api('/behaviors',null,{actionType:'VIEW',articleId:1},40101)
const username = 'm5_'+Date.now()
const password = randomUUID()
await api('/auth/register',null,{username,password,nickname:username,email:username+'@example.com'})
const login = async (account,password) => (await api('/auth/login',null,{account,password})).accessToken
const token = await login(username,password)
await api('/admin/metrics/overview',token,null,40301)
await api('/behaviors',token,{actionType:'STUDY',articleId:1,durationSec:30})
await api('/behaviors',token,{actionType:'SEARCH',keyword:'Redis'})
await api('/behaviors',token,{actionType:'STUDY',articleId:1,durationSec:-1},40001)
const {history} = await api('/users/me/library',token)
assert.equal(history[0].durationSec,30)
const results = await api('/recommendations/articles?limit=3',token)
assert(results.length && results.length<=3 && results.every(row=>row.status===1))
console.log('history',history.length,'recommendations',results.map(row=>row.id))
const admin = await login(process.env.INIT_ADMIN_USERNAME || 'admin',process.env.INIT_ADMIN_PASSWORD)
const summary = await api('/admin/metrics/overview',admin)
assert(summary.users>0 && summary.articles>0 && summary.dlq>=0)
console.log(summary)
console.log('M5 smoke PASS')
