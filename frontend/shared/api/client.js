import { request } from './http.js'

const room = id => `/rooms/${encodeURIComponent(id)}`
const round = (roomId, roundId) => `${room(roomId)}/rounds/${encodeURIComponent(roundId)}`

// 字段名和路径对应 docs/infra/openapi.yaml；无请求体的动作不发送 JSON。
export const api = {
  register: (username, password, signal) => request('POST', '/auth/register', { body: { username, password }, signal }),
  login: (username, password, signal) => request('POST', '/auth/login', { body: { username, password }, signal }),
  myRooms: signal => request('GET', '/rooms', { signal }),
  createRoom: (goal, signal) => request('POST', '/rooms', { body: { goal }, signal }),
  joinByCode: (code, signal) => request('POST', '/rooms/join', { body: { code }, signal }),
  getRoom: (roomId, signal) => request('GET', room(roomId), { signal }),
  listMembers: (id, signal) => request('GET', `${room(id)}/members`, { signal }),
  removeMember: (id, userId, signal) => request('DELETE', `${room(id)}/members/${encodeURIComponent(userId)}`, { signal }),
  updateNotice: (id, notice, signal) => request('PATCH', `${room(id)}/notice`, { body: { notice }, signal }),
  updateGoal: (roomId, goal, signal) => request('PATCH', room(roomId), { body: { goal }, signal }),
  applyToRoom: (roomId, signal) => request('POST', `${room(roomId)}/requests`, { signal }),
  listRequests: (roomId, signal) => request('GET', `${room(roomId)}/requests`, { signal }),
  reviewRequest: (roomId, requestId, action, signal) => request('POST', `${room(roomId)}/requests/${encodeURIComponent(requestId)}`, { body: { action }, signal }),
  leaveRoom: (roomId, signal) => request('POST', `${room(roomId)}/leave`, { signal }),
  listEvents: (roomId, after = 0, signal) => request('GET', `${room(roomId)}/events?after=${after}`, { signal }),
  startDirect: (roomId, previous_round_id, expected_goal, prompt, signal) => request('POST', `${room(roomId)}/rounds/direct`, { body: { previous_round_id, expected_goal, prompt }, signal }),
  clearAgentHistory: (roomId, signal) => request('DELETE', `${room(roomId)}/agent-history`, { signal }),
  startRound: (roomId, previous_round_id, expected_goal, config, signal) => request('POST', `${room(roomId)}/rounds`, { body: { previous_round_id, expected_goal, config }, signal }),
  submitAnswer: (roomId, roundId, entries, signal) => request('POST', `${round(roomId, roundId)}/answers`, { body: { entries }, signal }),
  previousAnswer: (roomId, roundId, signal) => request('GET', `${round(roomId, roundId)}/previous-answer`, { signal }),
  endCollection: (roomId, roundId, signal) => request('POST', `${round(roomId, roundId)}/end-collection`, { signal }),
  retryDecision: (roomId, roundId, signal) => request('POST', `${round(roomId, roundId)}/retry`, { signal }),
  startVote: (roomId, roundId, vote_seconds = 60, signal) => request('POST', `${round(roomId, roundId)}/vote`, { body: { vote_seconds }, signal }),
  castVote: (roomId, roundId, choice, signal) => request('POST', `${round(roomId, roundId)}/ballots`, { body: { choice }, signal }),
  endVote: (roomId, roundId, signal) => request('POST', `${round(roomId, roundId)}/end-vote`, { signal }),
}
