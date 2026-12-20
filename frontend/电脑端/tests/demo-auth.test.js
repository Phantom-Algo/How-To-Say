import test, { beforeEach } from 'node:test'
import assert from 'node:assert/strict'
import { getCurrentUser, login, logout, register } from '../src/services/demoAuth.js'

function memoryStorage() {
  const data = new Map()
  return {
    getItem: key => data.get(key) ?? null,
    setItem: (key, value) => data.set(key, String(value)),
    removeItem: key => data.delete(key),
  }
}

beforeEach(() => {
  globalThis.localStorage = memoryStorage()
  globalThis.sessionStorage = memoryStorage()
})

test('demo / demo 可以登录并退出', async () => {
  assert.equal(getCurrentUser(), null)
  assert.deepEqual(await login({ email: 'demo', password: 'demo' }), { id: 'demo', name: 'demo', email: 'demo' })
  assert.equal(getCurrentUser().id, 'demo')
  logout()
  assert.equal(getCurrentUser(), null)
})

test('演示账号不能用错误密码登录', async () => {
  await assert.rejects(login({ email: 'demo', password: 'wrong' }), /用户名或密码不正确/)
  assert.equal(getCurrentUser(), null)
})

test('新注册账号与演示账号相互独立', async () => {
  const person = await register({ name: '小明', email: 'person@example.com', password: 'password123' })
  assert.equal(getCurrentUser().id, person.id)
  logout()
  assert.equal((await login({ email: 'demo', password: 'demo' })).id, 'demo')
  logout()
  assert.equal((await login({ email: 'person@example.com', password: 'password123' })).id, person.id)
})
