const USERS_KEY = 'zenmeshuo.demo.users.v1'
const SESSION_KEY = 'zenmeshuo.demo.session.v1'
const DEMO_USER = Object.freeze({ id: 'demo', name: 'demo', email: 'demo' })

function readUsers() {
  try { return JSON.parse(localStorage.getItem(USERS_KEY) || '[]') } catch { return [] }
}

async function digest(password, salt) {
  const bytes = new TextEncoder().encode(`${salt}:${password}`)
  const hash = await crypto.subtle.digest('SHA-256', bytes)
  return Array.from(new Uint8Array(hash), byte => byte.toString(16).padStart(2, '0')).join('')
}

export function getCurrentUser() {
  const id = sessionStorage.getItem(SESSION_KEY)
  if (id === DEMO_USER.id) return { ...DEMO_USER }
  const user = readUsers().find(item => item.id === id)
  return user ? { id: user.id, name: user.name, email: user.email } : null
}

export async function register({ name, email, password }) {
  const users = readUsers()
  const normalized = email.trim().toLowerCase()
  if (users.some(user => user.email === normalized)) throw new Error('这个邮箱已经注册，请直接登录')
  const salt = crypto.randomUUID()
  const user = { id: crypto.randomUUID(), name: name.trim(), email: normalized, salt, hash: await digest(password, salt) }
  users.push(user)
  localStorage.setItem(USERS_KEY, JSON.stringify(users))
  sessionStorage.setItem(SESSION_KEY, user.id)
  return { id: user.id, name: user.name, email: user.email }
}

export async function login({ email, password }) {
  const identifier = email.trim().toLowerCase()
  if (identifier === DEMO_USER.email) {
    if (password !== 'demo') throw new Error('用户名或密码不正确')
    sessionStorage.setItem(SESSION_KEY, DEMO_USER.id)
    return { ...DEMO_USER }
  }
  const user = readUsers().find(item => item.email === identifier)
  if (!user || user.hash !== await digest(password, user.salt)) throw new Error('用户名或密码不正确')
  sessionStorage.setItem(SESSION_KEY, user.id)
  return { id: user.id, name: user.name, email: user.email }
}

export function logout() { sessionStorage.removeItem(SESSION_KEY) }
