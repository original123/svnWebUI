import { reactive } from 'vue'

export type Level = 'rw' | 'r' | 'no'
export interface User { id: string; name: string; trueName: string; admin: boolean; active: boolean; roles: string[]; /** 连同上级角色 */ all: string[]; weak: boolean }
export interface Role { id: string; name: string }
export interface Repo { id: string; name: string; mark: string; enable: boolean; all: Level; readOnly: boolean; url: string; exists: boolean; rev: number }
export interface Cred { name: string; trueName: string; pass: string }
export interface Me { id: string; name: string; trueName: string; admin: boolean; weak: boolean }

export const LEVELS: { v: Level; t: string; d: string }[] = [
  { v: 'rw', t: '可改', d: '能下载，也能提交修改' },
  { v: 'r', t: '只看', d: '能下载，不能提交' },
  { v: 'no', t: '看不到', d: '不会出现在对方的目录里' },
]
export const levelText = (l: Level) => LEVELS.find((x) => x.v === l)!.t

export const store = reactive({
  me: null as Me | null,
  users: [] as User[],
  roles: [] as Role[],
  repos: [] as Repo[],
  creds: null as { title: string; list: Cred[] } | null,
  toast: null as { text: string; bad: boolean } | null,
})

let timer = 0
export function toast(text: string, bad = false) {
  store.toast = { text, bad }
  clearTimeout(timer)
  timer = window.setTimeout(() => (store.toast = null), bad ? 6000 : 2600)
}

export class ApiError extends Error {
  constructor(public status: number, msg: string) { super(msg) }
}

export async function api<T = any>(path: string, body?: unknown): Promise<T> {
  let r: Response
  try {
    r = await fetch('/api/' + path, body === undefined ? {} : {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', 'X-Requested-With': 'svnwebui' },
      body: JSON.stringify(body),
    })
  } catch {
    throw new ApiError(0, '连不上服务器，请检查网络')
  }
  const j = await r.json().catch(() => null)
  if (r.status === 401 && path !== 'login') store.me = null
  if (!r.ok) throw new ApiError(r.status, j?.err || '操作失败')
  return j as T
}

/** 执行操作，失败时提示原因；成功返回 true */
export async function run(fn: () => Promise<unknown>, done?: string): Promise<boolean> {
  try {
    await fn()
    if (done) toast(done)
    return true
  } catch (e) {
    toast((e as Error).message, true)
    return false
  }
}

export async function loadPeople() {
  const j = await api<{ users: User[]; roles: Role[] }>('users')
  store.users = j.users.sort((a, b) => Number(b.active) - Number(a.active) || a.name.localeCompare(b.name))
  const n = (r: Role) => store.users.filter((u) => u.active && u.roles[0] === r.id).length
  store.roles = j.roles.sort((a, b) => n(b) - n(a) || a.name.localeCompare(b.name, 'zh-CN'))
}
export async function loadRepos() {
  store.repos = await api<Repo[]>('repos')
}

export const showName = (u?: { name: string; trueName: string }) => (u ? u.trueName || u.name : '')
export const userById = (id: string) => store.users.find((u) => u.id === id)
/** 01_研发 → 编号和名称分开显示 */
export function splitName(s: string) {
  const m = /^(\d+)[_.\-、 ]+(.+)$/.exec(s)
  return m ? { no: m[1], name: m[2] } : { no: '', name: s }
}
export function hue(s: string) {
  let h = 0
  for (const c of s) h = (h * 31 + c.charCodeAt(0)) % 360
  return h
}

export async function copy(text: string, tip = '已复制'): Promise<boolean> {
  try {
    if (navigator.clipboard) await navigator.clipboard.writeText(text)
    else throw 0
  } catch {
    // http 访问时浏览器不开放剪贴板接口，用选中文本的办法复制
    const t = document.createElement('textarea')
    t.value = text
    t.style.cssText = 'position:fixed;opacity:0'
    const host = document.querySelector('dialog[open]') || document.body
    host.appendChild(t)
    t.select()
    const ok = document.execCommand('copy')
    t.remove()
    if (!ok) { toast('复制失败，请手动选中复制', true); return false }
  }
  toast(tip)
  return true
}
