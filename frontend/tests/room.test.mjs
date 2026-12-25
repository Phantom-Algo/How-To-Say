import assert from 'node:assert/strict'
import { test } from 'node:test'
import { readFileSync } from 'node:fs'
import { api } from '../shared/api/client.js'
import { formatTime, directoryGroups, mergeRoom, questionnaire, readEvents, secondsLeft, validateRound } from '../shared/room.js'

const examples = JSON.parse(readFileSync(new URL('../../docs/infra/examples.json', import.meta.url)))
const room = examples.Room

test('直接决策只发三个字段，清空无请求体', async t => {
  const fetch = t.mock.method(globalThis, 'fetch', async () => Response.json(room))
  await api.startDirect('a/b', 'r1', '今晚去哪吃', '改到明天中午')
  await api.clearAgentHistory('a/b')
  const [direct, clear] = fetch.mock.calls.map(call => call.arguments)
  assert.equal(direct[0], '/api/v1/rooms/a%2Fb/rounds/direct')
  assert.deepEqual(JSON.parse(direct[1].body), examples.StartDirect)
  assert.equal(clear[0], '/api/v1/rooms/a%2Fb/agent-history')
  assert.equal(clear[1].method, 'DELETE')
  assert.equal(clear[1].body, undefined)
  assert.equal(clear[1].headers['Content-Type'], undefined)
})

test('旧群、低版本与同版本晚到的回执不会回滚公告或时钟', () => {
  const sent = { ...room, current: { ...room.current, submitted: true, voted: true } }
  assert.equal(mergeRoom(sent, { ...room, room_id: 'other' }), sent)
  assert.equal(mergeRoom(sent, { ...room, revision: 1 }), sent)
  assert.equal(mergeRoom(sent, room), sent)
  const recent = { ...room, server_now: '2026-12-18T17:30:01+08:00' }
  const merged = mergeRoom(recent, sent)
  assert.equal(merged.server_now, recent.server_now)
  assert.equal(merged.current.submitted, true)
  assert.equal(merged.current.voted, true)
  const next = { ...room, revision: 7, current: { ...room.current, round_id: 'r2' } }
  assert.equal(mergeRoom(merged, next), next)
})

test('剩余秒数以服务端时刻为准，截止锁定', () => {
  assert.equal(secondsLeft(room.current.deadline_at, room.server_now, 299999), 1)
  assert.equal(secondsLeft(room.current.deadline_at, room.server_now, 300000), 0)
  assert.equal(secondsLeft(room.current.deadline_at, room.server_now, 302000), 0)
})

test('问卷沿用模板和当前公告，不带 type、旧 prompt 和副本引用', () => {
  const original = room.current.config
  const direct = { config: { type: 'DIRECT', prompt: '旧要求', notice: '新公告' }, questionnaire_template: original }
  const draft = questionnaire(direct)
  assert.deepEqual(Object.keys(draft).sort(), ['collect_seconds','notice','prompt','sections'])
  assert.equal(draft.prompt, '')
  assert.equal(draft.notice, '新公告')
  assert.deepEqual(draft.sections, original.sections)
  draft.sections[0].title = '改名'
  assert.notEqual(original.sections[0].title, '改名')
  assert.equal(questionnaire({ config: { type: 'DIRECT' } }).sections.length, 2)
})

test('码点、空题、同名、直接输入和时长边界', () => {
  const draft = questionnaire()
  assert.ok(validateRound(draft, true).prompt)
  draft.prompt = '🌙'.repeat(1000)
  draft.sections[0].title = '🌙'.repeat(20)
  assert.deepEqual(validateRound(draft, false), {})
  draft.sections[1].title = ' ' + draft.sections[0].title
  draft.prompt += '月'
  draft.collect_seconds = 29
  draft.notice = '字'.repeat(501)
  const fields = validateRound(draft, false)
  assert.equal(Object.keys(fields).length, 4)
  assert.ok(fields['config.sections[1].title'])
  assert.ok(validateRound({ ...draft, sections: [] }, false)['config.sections'])
})

test('离线翻页按 seq 去重，空页跳过不可见的入群前消息', async () => {
  const items = examples.Feed.items
  const cursors = []
  const result = await readEvents(7, 10, async after => {
    cursors.push(after)
    return after === 7 ? { items: items.slice(0,2), next_after: 9, has_more: true } :
      { items: items.slice(1), next_after: 10, has_more: false }
  })
  assert.deepEqual(cursors, [7,9])
  assert.deepEqual(result.items, items)
  assert.deepEqual(await readEvents(0, 10, async () => ({ items: [], next_after: 0, has_more: false })), { items: [], after: 10 })
})

test('无群或仅有一种身份时隐藏整个空分组', () => {
  const order = { OWNER: 'recent', MEMBER: 'recent' }
  assert.deepEqual(directoryGroups([], order), [])
  for (const role of ['OWNER', 'MEMBER']) {
    const groups = directoryGroups([{ role, room_id: 'one' }], order)
    assert.deepEqual(groups.map(group => group.role), [role])
  }
})

test('两组独立按最后消息或建群时间倒序，无消息的群使用建群时间', () => {
  const rooms = ['OWNER', 'MEMBER'].flatMap(role => [
    { role, room_id: 'new', created_at: '2026-12-23T02:00:00Z', last_message_at: null },
    { role, room_id: 'active', created_at: '2026-12-21T01:00:00Z', last_message_at: '2026-12-23T11:00:00+08:00' },
    { role, room_id: 'quiet', created_at: '2026-12-22T01:00:00Z', last_message_at: '2026-12-23T01:00:00Z' },
  ])
  const ids = group => group.rooms.map(room => room.room_id)
  const recent = ['active', 'new', 'quiet']
  assert.deepEqual(directoryGroups(rooms, { OWNER: 'recent', MEMBER: 'recent' }).map(ids), [recent, recent])
  assert.deepEqual(directoryGroups(rooms, { OWNER: 'created', MEMBER: 'recent' }).map(ids),
    [['new', 'quiet', 'active'], recent])
})

test('聊天时间按上海日期跨年，当年省略年份', () => {
  const now = '2027-01-01T00:01:00+08:00'
  assert.equal(formatTime('2026-12-31T16:00:05Z', now), '01/01 00:00:05')
  assert.equal(formatTime('2026-12-31T15:59:59Z', now), '26/12/31 23:59:59')
})

test('群设置只对公告发送请求体，移人按群和成员 ID 定位', async t => {
  const fetch = t.mock.method(globalThis, 'fetch', async () => Response.json({}))
  await api.listMembers('g/1')
  await api.removeMember('g/1', 'u 2')
  await api.updateNotice('g/1', '')
  assert.deepEqual(fetch.mock.calls.map(({ arguments: [url, options] }) => [url, options.method, options.body]), [
    ['/api/v1/rooms/g%2F1/members', 'GET', undefined],
    ['/api/v1/rooms/g%2F1/members/u%202', 'DELETE', undefined],
    ['/api/v1/rooms/g%2F1/notice', 'PATCH', '{"notice":""}'],
  ])
})
