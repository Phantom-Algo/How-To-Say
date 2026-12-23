const base = import.meta.env?.VITE_API_BASE || '/api/v1'
const TOKEN_KEY = 'zenmeshuo.api.session.v1'

export class ApiError extends Error {
  constructor(status, code, message, field) {
    super(message || '请求失败')
    this.name = 'ApiError'
    this.status = status
    this.code = code || 'UNKNOWN'
    this.field = field || null
  }
}

export function getSession() {
  try {
    const session = JSON.parse(sessionStorage.getItem(TOKEN_KEY) || 'null')
    const expiry = Date.parse(session?.expires_at)
    if (!session?.access_token || !Number.isFinite(expiry) || expiry <= Date.now()) { sessionStorage.removeItem(TOKEN_KEY); return null }
    return session
  } catch { return null }
}
export function saveSession(session, username) {
  sessionStorage.setItem(TOKEN_KEY, JSON.stringify({ ...session, username }))
}
export function clearSession() { sessionStorage.removeItem(TOKEN_KEY) }

export async function request(method, path, { body, signal } = {}) {
  const token = getSession()?.access_token
  const headers = { Accept: 'application/json' }
  if (token && !path.startsWith('/auth/')) headers.Authorization = `Bearer ${token}`
  if (body !== undefined) headers['Content-Type'] = 'application/json'
  const timeout = AbortSignal.timeout(12000)
  let response, payload
  try {
    response = await fetch(`${base}${path}`, { method, headers, body: body === undefined ? undefined : JSON.stringify(body), signal: signal ? AbortSignal.any([signal, timeout]) : timeout, cache: 'no-store' })
    payload = await response.json()
  } catch (error) {
    if (response && !response.ok) throw new ApiError(response.status, 'HTTP', `请求失败（${response.status}）`)
    if (timeout.aborted) throw new ApiError(0, 'TIMEOUT', '请求超时，请先确认最新状态')
    if (error.name === 'AbortError') throw error
    throw new ApiError(0, 'NETWORK', '网络连接失败，请稍后重试')
  }
  if (!response.ok) throw new ApiError(response.status, payload?.code, payload?.message || `请求失败（${response.status}）`, payload?.field)
  return payload
}
