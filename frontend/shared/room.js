export const phases = {
  COLLECTING: '收集中', DECIDING: '生成中', PUBLISHED: '已公示', VOTING: '投票中',
  CLOSED: '已结算', EMPTY: '无人提交', FAILED: '生成失败',
}

const chatTime = new Intl.DateTimeFormat('zh-CN', {
  timeZone: 'Asia/Shanghai', year: 'numeric', month: '2-digit', day: '2-digit',
  hour: '2-digit', minute: '2-digit', second: '2-digit', hourCycle: 'h23',
})

export function formatTime(value, now = Date.now()) {
  const text = chatTime.format(new Date(value))
  return text.slice(text.slice(0, 4) === chatTime.format(new Date(now)).slice(0, 4) ? 5 : 2)
}

export function mergeRoom(old, next) {
  if (!old) return next
  if (old.room_id !== next.room_id || next.revision < old.revision) return old
  const latest = next.revision === old.revision && Date.parse(next.server_now) <= Date.parse(old.server_now) ? old : next
  if (!old.current || old.current.round_id !== next.current?.round_id || !latest.current.eligible) return latest
  const submitted = old.current.submitted || next.current.submitted
  const voted = old.current.voted || next.current.voted
  if (submitted === latest.current.submitted && voted === latest.current.voted) return latest
  return { ...latest, current: { ...latest.current, submitted, voted } }
}

export function secondsLeft(end, serverNow, elapsed) {
  return Math.max(0, Math.ceil((Date.parse(end) - Date.parse(serverNow) - elapsed) / 1000))
}

export function questionnaire(current) {
  const template = current?.config.type === 'DIRECT' ? current.questionnaire_template : current?.config
  const sections = template?.sections ?? [{ key: 'want', title: '想要的' }, { key: 'avoid', title: '不想要的' }]
  return {
    prompt: '', notice: current?.config.notice ?? '', collect_seconds: template?.collect_seconds ?? 300,
    sections: sections.map(({ key, title }) => ({ key, title })),
  }
}

export function validateRound(config, direct) {
  const errors = {}
  const excess = (field, text, limit) => {
    const overflow = Array.from(text).length - limit
    if (overflow > 0) errors[field] = `请删减 ${overflow} 字`
  }
  if (direct && !config.prompt.trim()) errors.prompt = '请填写决策要求'
  excess(direct ? 'prompt' : 'config.prompt', config.prompt, 1000)
  if (direct) return errors
  excess('config.notice', config.notice, 500)
  if (!config.sections.length) errors['config.sections'] = '请至少添加 1 个问题'
  const titles = new Map()
  config.sections.forEach(({ title }, i) => {
    const field = `config.sections[${i}].title`
    const name = title.trim()
    if (!name) errors[field] = '请填写题目'
    else if (titles.has(name)) errors[field] = `与第 ${titles.get(name)} 个问题重名，请修改标题`
    else excess(field, name, 20)
    if (!titles.has(name)) titles.set(name, i + 1)
  })
  if (!Number.isInteger(config.collect_seconds) || config.collect_seconds < 30 || config.collect_seconds > 1800)
    errors['config.collect_seconds'] = '请填写 30–1800 之间的整数'
  return errors
}

export async function readEvents(after, latest, fetchPage) {
  const items = []
  let page
  do {
    page = await fetchPage(after)
    for (const item of page.items) {
      if (item.seq > after) {
        items.push(item)
        after = item.seq
      }
    }
    after = page.next_after
  } while (page.has_more)
  // 入群前的事件不可见，服务端可能返回空页和原游标。
  return { items, after: Math.max(latest, after) }
}

export function directoryGroups(rooms, order) {
  const groups = [
    { role: 'OWNER', title: '我的群' },
    { role: 'MEMBER', title: '我加入的群' },
  ]
  for (const group of groups) {
    const recent = order[group.role] === 'recent'
    const time = room => Date.parse(recent ? room.last_message_at ?? room.created_at : room.created_at)
    group.rooms = rooms.filter(room => room.role === group.role).sort((a, b) => time(b) - time(a))
  }
  return groups.filter(group => group.rooms.length)
}
