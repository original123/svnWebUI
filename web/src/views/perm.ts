import type { Level, User } from '../api'
import { store } from '../api'

export type Kind = 'user' | 'role'
export interface Row { type: Kind; id: string; path: string; level: Level }
export const keyOf = (t: Kind, id: string, path: string) => `${t}\n${id}\n${path}`
const rank = { rw: 2, r: 1, no: 0 }
export const parent = (p: string) => (p.lastIndexOf('/') <= 0 ? '/' : p.slice(0, p.lastIndexOf('/')))
export const dirName = (p: string) => (p === '/' ? '整个仓库' : p.slice(p.lastIndexOf('/') + 1))
export type Got = { level: Level; from: string }
export type Map1 = Record<string, Level>

/** 和后端 PermService 同一套规则：越靠近目标目录越优先；同一目录个人优先于角色 */
function roleAt(m: Map1, roles: string[], path: string): Got | null {
  let best: Got | null = null
  for (const id of roles) {
    const l = m[keyOf('role', id, path)]
    if (l && (!best || rank[l] > rank[best.level])) best = { level: l, from: `角色“${store.roles.find((r) => r.id === id)?.name ?? ''}”` }
  }
  return best
}
/** 不算自己在这个目录上的设置时，会是什么权限 */
export function inherited(m: Map1, all: Level, t: Kind, id: string, path: string, user?: User): Got {
  if (t === 'user') {
    const r = roleAt(m, user!.all, path)
    if (r) return r
  }
  if (path === '/') return { level: all, from: '默认' }
  const up = parent(path), own = m[keyOf(t, id, up)]
  return own ? { level: own, from: `上级“${dirName(up)}”` } : inherited(m, all, t, id, up, user)
}
export function effective(m: Map1, all: Level, t: Kind, id: string, path: string, user?: User): Level {
  return m[keyOf(t, id, path)] ?? inherited(m, all, t, id, path, user).level
}
