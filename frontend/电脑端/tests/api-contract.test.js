import test, { beforeEach, afterEach } from 'node:test'
import assert from 'node:assert/strict'
import { api } from '../src/api/client.js'
import { ApiError, saveSession, clearSession } from '../src/api/http.js'

const originalFetch = globalThis.fetch
beforeEach(() => {
  const data = new Map()
  globalThis.sessionStorage = {
    getItem: key => data.get(key) ?? null,
    setItem: (key, value) => data.set(key, String(value)),
    removeItem: key => data.delete(key),
  }
})
afterEach(() => { globalThis.fetch = originalFetch })

function capture(payload = {}) {
  let call
  globalThis.fetch = async (url, options) => {
    call = { url, ...options }
    return { ok: true, json: async () => payload }
  }
  return () => call
}

test('账号使用 username/password，并从同源 /api/v1 请求', async () => {
  const called = capture({ access_token: 'token', user_id: 'u1', expires_at: '2099-01-01T00:00:00Z' })
  await api.login('alice', 'password123')
  assert.equal(called().url, '/api/v1/auth/login')
  assert.deepEqual(JSON.parse(called().body), { username: 'alice', password: 'password123' })
  assert.equal(called().method, 'POST')
})

test('已有会话时注册和登录仍不发送旧令牌', async () => {
  const called = capture({})
  saveSession({ access_token: 'old-token', user_id: 'u1', expires_at: '2099-01-01T00:00:00Z' }, 'alice')
  await api.login('bob', 'password123')
  assert.equal(called().headers.Authorization, undefined)
  await api.register('carol', 'password123')
  assert.equal(called().headers.Authorization, undefined)
})

test('六位群码保留前导零，Bearer 只在已有会话时附加', async () => {
  const called = capture({})
  saveSession({ access_token: 'secret', user_id: 'u1', expires_at: '2099-01-01T00:00:00Z' }, 'alice')
  await api.joinByCode('001234')
  assert.equal(called().url, '/api/v1/rooms/join')
  assert.deepEqual(JSON.parse(called().body), { code: '001234' })
  assert.equal(called().headers.Authorization, 'Bearer secret')
  clearSession()
})

test('无 body 动作不发送空 JSON，路径 ID 会编码', async () => {
  const called = capture({})
  await api.endCollection('r/1', 'round 2')
  assert.equal(called().url, '/api/v1/rooms/r%2F1/rounds/round%202/end-collection')
  assert.equal(called().body, undefined)
  assert.equal(called().headers['Content-Type'], undefined)
})

test('字段错误保留 HTTP 状态、业务码和字段路径', async () => {
  globalThis.fetch = async () => ({ ok: false, status: 422, json: async () => ({ code: 'INVALID_INPUT', message: '标题重复', field: 'config.sections[2].title' }) })
  await assert.rejects(api.startRound('r1', null, '去哪玩', { prompt: '', notice: '', sections: [], collect_seconds: 300 }), error => {
    assert.ok(error instanceof ApiError)
    assert.equal(error.status, 422)
    assert.equal(error.code, 'INVALID_INPUT')
    assert.equal(error.field, 'config.sections[2].title')
    return true
  })
})
