import * as demo from './demoAuth'
import { api } from '../api/client.js'
import { clearSession, getSession, saveSession } from '../api/http.js'

export const liveMode = import.meta.env?.VITE_MOCK === 'false'
export function getCurrentUser() {
  if (!liveMode) return demo.getCurrentUser()
  const session = getSession()
  return session ? { id: session.user_id, name: session.username, email: '' } : null
}
export async function register({ name, email, password }) {
  if (!liveMode) return demo.register({ name, email, password })
  const username = name.trim()
  const session = await api.register(username, password)
  saveSession(session, username)
  return { id: session.user_id, name: username, email: '' }
}
export async function login({ email, password }) {
  if (!liveMode) return demo.login({ email, password })
  const username = email.trim()
  const session = await api.login(username, password)
  saveSession(session, username)
  return { id: session.user_id, name: username, email: '' }
}
export function logout() { liveMode ? clearSession() : demo.logout() }
