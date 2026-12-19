import assert from 'node:assert/strict'
import { randomUUID } from 'node:crypto'
import { setTimeout as sleep } from 'node:timers/promises'

const root = 'http://127.0.0.1:8080/api/v1'
async function request(path, token, body, method = body ? 'POST' : 'GET') {
  const headers = { 'X-Request-Id': randomUUID(), 'Idempotency-Key': randomUUID() }
  if (token) headers.Authorization = 'Bearer ' + token
  if (body && !(body instanceof FormData)) {
    headers['Content-Type'] = 'application/json'
    body = JSON.stringify(body)
  }
  return fetch(root + path, { headers, method, body, signal: AbortSignal.timeout(240000) })
}
async function api(...args) {
  const result = await (await request(...args)).json()
  assert.equal(result.code, 0, result.message)
  return result.data
}
async function register() {
  const username = 'qa_' + randomUUID().slice(0, 10).replace('-', '')
  const password = randomUUID()
  await api('/auth/register', null, { username, password, nickname:username, email: username+'@example.com' })
  return (await api('/auth/login', null, { account:username, password })).accessToken
}
async function ask(token, mode, message, documentIds = []) {
  const { id } = await api('/ai/sessions', token, { title:message, mode })
  const response = await request('/ai/chat/stream', token, { sessionId:id, mode, message, documentIds })
  const raw = await response.text()
  assert.match(response.headers.get('content-type'), /text\/event-stream/, raw.slice(0,150))
  const events = raw.trim().split(/\r?\n\r?\n/).map(frame => {
    const [name, data] = frame.split(/\r?\n/)
    return { name:name.slice(6).trim(), ...JSON.parse(data.slice(5)) }
  })
  console.log(mode, events.filter((e,i) => e.name !== events[i-1]?.name).map(e=>e.name).join(' → '),
    events.filter(e=>e.name==='delta').length, 'deltas', events.at(-1))
  console.log(events.filter(e=>['tool_start','tool_result','citation'].includes(e.name))
    .map(({name,tool,summary,id,title})=>[name,tool,summary,id,title].filter(Boolean).join(' ')))
  assert.equal(events[0].name, 'meta')
  assert.equal(events.at(-1).name, 'done')
  const answer = events.map(e=>e.content || '').join('')
  const history = await api('/ai/sessions/'+id+'/messages',token)
  assert.equal(history.at(-1).content,answer)
  return { events, answer, raw, id }
}
const a = await register()
const b = await register()
const form = new FormData()
const marker = randomUUID()
form.append('scope','PRIVATE')
form.append('file',new Blob(['# Redis 私有笔记\nSECRET_ALPHA_2026 对应的校验值为 '+marker+'。Redis 使用 RDB 快照。']), 'redis.md')
const doc = await api('/kb/documents',a,form)
console.log(doc)
assert.equal(doc.parseStatus,'PENDING')
const id = doc.documentId
let status = doc.parseStatus
for (let i=0;i<300 && !['FAILED','READY'].includes(status);i++) {
  await sleep(400)
  const row = (await api('/kb/documents?scope=PRIVATE',a)).items.find(x=>x.documentId===id)
  if(row.parseStatus!==status) console.log(id,row.parseStatus,row.chunkCount)
  status=row.parseStatus
}
assert.equal(status,'READY')
const query = 'SECRET_ALPHA_2026 对应的校验值是什么？'
const own = await ask(a,'RAG',query,[id])
assert(own.events.some(e=>e.name==='citation' && e.id===id && e.snippet.includes(marker)))
for (const filter of [[],[id]]) {
  const other = await ask(b,'RAG',query,filter)
  assert(!other.raw.includes(marker))
  assert(!other.events.some(e=>e.name==='citation' && e.id===id))
}
assert(!(await api('/kb/documents',b)).items.some(x=>x.documentId===id))
assert([403,404].includes((await request('/kb/documents/'+id,b,null,'DELETE')).status))
assert([403,404].includes((await request('/ai/sessions/'+own.id+'/messages',b)).status))
console.log('Private RAG, forced documentIds, list, delete and session isolation PASS')
await api('/kb/documents/'+id,a,null,'DELETE')
console.log('Owner delete PASS')

for (const question of [
  '根据我最近的学习记录推荐3篇Redis文章并制定学习计划',
  '根据我最近的学习记录，推荐 3 篇 Redis 文章并制定 3 天学习计划'
]) {
  const { events, answer } = await ask(a,'AGENT',question)
  assert.match(events.map(e=>e.name).join(' '), /^meta (tool_start tool_result )+(citation )+(delta )+done$/)
  assert(events.some(e=>e.tool==='get_user_learning_history'))
  assert(events.filter(e=>e.name==='tool_start').length <= 4)
  console.log(answer)
  const articles = events.filter(e=>e.sourceType==='ARTICLE')
  assert(new Set(articles.map(e=>e.id)).size >= 3)
  for (const item of articles.slice(0,3)) assert(answer.includes(item.title), item.title)
  if (question.includes('3 天')) {
    for (const day of ['一1','二2','三3']) {
      assert(new RegExp('(第\\s*['+day+']\\s*[天日]|Day\\s*'+day[1]+')','i').test(answer))
    }
  }
}
const chat = await ask(a,'CHAT','用一句话说明 Redis 的用途。')
assert(chat.answer.length)
console.log('M4 PASS')
