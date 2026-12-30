<script setup lang="ts">
import { computed, onBeforeUnmount, provide, reactive, ref, watch } from 'vue'
import { ChevronDown, ChevronRight, FolderTree, Lock, Search, Undo2, Users } from '@lucide/vue'
import { api, ApiError, levelText, loadPeople, loadRepos, run, showName, splitName, store, toast, type Level, type Repo, type Role, type User } from '../api'
import { guard } from '../guard'
import Avatar from '../ui/Avatar.vue'
import LevelBadge from '../ui/Level.vue'
import LevelMenu from '../ui/LevelMenu.vue'
import Modal from '../ui/Modal.vue'
import DirTree from './DirTree.vue'
import { dirName, effective, inherited, keyOf, type Kind, type Map1, type Row } from './perm'

const repos = computed(() => store.repos.filter((r) => r.exists))
const saved = sessionStorage.getItem('repo')
const repo = ref<Repo | undefined>(repos.value.find((r) => r.id === saved) || repos.value.find((r) => r.enable && !r.readOnly) || repos.value[0])
const next = ref<Repo | null>(null)
const data = reactive({ repoId: '', gone: [] as string[], ver: '', all: 'no' as Level, dirs: [] as string[], base: {} as Map1, now: {} as Map1, loading: true, err: '' })
const kw = ref(''), folded = reactive(new Set<string>()), onlyDiff = ref(false)
const review = ref(false), saving = ref(false)
const menu = ref<{ anchor: HTMLElement; t: Kind; id: string; path: string; user?: User } | null>(null)
const who = ref<{ t: Kind; id: string; user?: User; name: string } | null>(null)
const dir = ref<string | null>(null)
const kids = ref<string[]>([])

let seq = 0
async function load(keep: { type: Kind; id: string; path: string; level: Level | null }[] = []) {
  if (!repo.value) { data.loading = false; return }
  const id = repo.value.id, me = ++seq
  // 换仓库时先清空，绝不能把上一个仓库的修改存到这个仓库
  if (data.repoId !== id) Object.assign(data, { repoId: id, ver: '', dirs: [], gone: [], base: {}, now: {} })
  data.loading = true
  data.err = ''
  menu.value = null
  sessionStorage.setItem('repo', id)
  try {
    const [j] = await Promise.all([api<{ ver: string; all: Level; dirs: string[]; rows: Row[]; gone: string[] }>('perm?repoId=' + id), loadPeople(), loadRepos()])
    // 只认最后一次请求的结果
    if (me !== seq) return
    repo.value = store.repos.find((r) => r.id === id) || repo.value
    const m: Map1 = {}
    for (const r of j.rows) m[keyOf(r.type, r.id, r.path)] = r.level
    const now = { ...m }
    for (const c of keep) c.level ? (now[keyOf(c.type, c.id, c.path)] = c.level) : delete now[keyOf(c.type, c.id, c.path)]
    Object.assign(data, { ver: j.ver, all: j.all, dirs: j.dirs, gone: j.gone, base: m, now })
  } catch (e) {
    if (me !== seq) return
    data.err = (e as Error).message
  }
  data.loading = false
}
load()

const cols = computed(() => ['/', ...data.dirs.map((d) => '/' + d)])
const changes = computed(() => {
  const res: { type: Kind; id: string; path: string; level: Level | null; old: Level | null }[] = []
  for (const k of new Set([...Object.keys(data.base), ...Object.keys(data.now)])) {
    if (data.base[k] === data.now[k]) continue
    const [type, id, path] = k.split('\n') as [Kind, string, string]
    res.push({ type, id, path, level: data.now[k] ?? null, old: data.base[k] ?? null })
  }
  return res
})
watch(() => changes.value.length, (n) => (guard.dirty = n > 0))
onBeforeUnmount(() => (guard.dirty = false))

const userOf = (id: string) => store.users.find((u) => u.id === id)
const nameOf = (t: Kind, id: string) => (t === 'user' ? showName(userOf(id)) || '已删除的账号' : `角色“${store.roles.find((r) => r.id === id)?.name ?? ''}”`)
const eff = (t: Kind, id: string, path: string, u?: User) => effective(data.now, data.all, t, id, path, u)
const own = (t: Kind, id: string, path: string) => data.now[keyOf(t, id, path)]
const isChanged = (t: Kind, id: string, path: string) => data.now[keyOf(t, id, path)] !== data.base[keyOf(t, id, path)]
/** 这个目录下面还有几个更细的设置 */
const deeper = computed(() => {
  const c: Record<string, number> = {}
  for (const k of Object.keys(data.now)) {
    const [t, id, p] = k.split('\n'), top = '/' + p.split('/')[1]
    if (p !== '/' && p !== top) c[keyOf(t as Kind, id, top)] = (c[keyOf(t as Kind, id, top)] || 0) + 1
  }
  return c
})
/** 鼠标停在格子上时说明权限从哪来 */
const tip = (t: Kind, id: string, path: string, u?: User) => {
  const l = own(t, id, path)
  return `${nameOf(t, id)} · ${dirName(path)}\n` + (l ? `${levelText(l)}，在这里单独设的` : (({ level, from }) => `${levelText(level)}，跟随${from}`)(inherited(data.now, data.all, t, id, path, u)))
}
const hasOwn = (u: User) => Object.keys(data.now).some((k) => k.startsWith(`user\n${u.id}\n`))

const groups = computed(() => {
  const q = kw.value.trim().toLowerCase()
  const us = store.users.filter((u) => u.active && (!q || (u.name + u.trueName).toLowerCase().includes(q)) && (!onlyDiff.value || hasOwn(u)))
  const res: { role: Role | null; users: User[] }[] = store.roles.map((r) => ({ role: r, users: us.filter((u) => u.roles[0] === r.id) }))
  const none = us.filter((u) => !store.roles.some((r) => r.id === u.roles[0]))
  if (none.length) res.push({ role: null, users: none })
  return res.filter((g) => g.users.length || (!q && !onlyDiff.value))
})

function open(e: MouseEvent, t: Kind, id: string, path: string, user?: User) {
  const a = e.currentTarget as HTMLElement
  menu.value = menu.value?.anchor === a ? null : { anchor: a, t, id, path, user }
}
function pick(l: Level | null) {
  const m = menu.value!, k = keyOf(m.t, m.id, m.path)
  if (l === null) delete data.now[k]
  else data.now[k] = l
  menu.value = null
  m.anchor.focus()
}
provide('perm', { eff, own, isChanged, open })

function choose(r: Repo) {
  if (r.id === repo.value?.id || saving.value) return
  if (guard.dirty) next.value = r
  else { repo.value = r; load() }
}
async function save() {
  saving.value = true
  try {
    await api('perm/save', { repoId: data.repoId, ver: data.ver, changes: changes.value.map(({ type, id, path, level }) => ({ type, id, path, level })) })
    review.value = false
    await load()
    toast('权限已生效')
  } catch (e) {
    review.value = false
    if ((e as ApiError).status === 409) {
      await load(changes.value)
      toast('别人刚改过这个仓库的权限，已更新到最新。你的修改还在，请再检查一遍后保存', true)
    } else toast((e as Error).message, true)
  }
  saving.value = false
}
async function openDir(p: string) {
  dir.value = p
  kids.value = []
  if (p !== '/') await run(async () => { const r = await api<string[]>(`dirs?repoId=${repo.value!.id}&path=${encodeURIComponent(p)}`); if (dir.value === p) kids.value = r })
  else kids.value = data.dirs
}
const crumbs = computed(() => { const s = (dir.value || '/').split('/').filter(Boolean); return [{ n: '整个仓库', p: '/' }, ...s.map((n, i) => ({ n, p: '/' + s.slice(0, i + 1).join('/') }))] })
/** 仓库只读或停用时，实际能做的比设置的少 */
const real = (l: Level): Level => (!repo.value!.enable ? 'no' : repo.value!.readOnly && l === 'rw' ? 'r' : l)
const byLevel = computed(() => {
  const us = store.users.filter((u) => u.active)
  return (['rw', 'r', 'no'] as Level[]).map((l) => ({ l, users: us.filter((u) => real(eff('user', u.id, dir.value!, u)) === l) }))
})
/** 设过权限、但已经改名或删除的目录 */
const showGone = ref(false)
const goneRows = computed(() => Object.keys(data.now).map((k) => k.split('\n') as [Kind, string, string]).filter((x) => data.gone.includes(x[2])).sort((a, b) => a[2].localeCompare(b[2])))
function clearGone() {
  for (const [t, id, p] of goneRows.value) delete data.now[keyOf(t, id, p)]
  showGone.value = false
}
</script>

<template>
  <div class="page pg">
    <div class="head">
      <div class="t"><h1>目录权限</h1><p>格子里写的就是现在的权限，点一下就能改。一批人一起改，改角色那一行；个别人不一样，再改本人那一行。</p></div>
    </div>
    <div v-if="!repos.length" class="card empty"><h2>还没有仓库</h2><p>到“仓库”页面新建一个，再回来设权限。</p></div>
    <template v-else>
      <div class="bar">
        <div class="seg" role="tablist" aria-label="选择仓库">
          <button v-for="r in repos" :key="r.id" role="tab" :aria-selected="r.id === repo?.id" :class="{ on: r.id === repo?.id }" @click="choose(r)">{{ r.name }}</button>
        </div>
        <span v-if="repo?.mark" class="sub small">{{ repo.mark }}</span>
        <span class="sp" />
        <label class="only"><input v-model="onlyDiff" type="checkbox" />只看单独设过的人</label>
        <div class="search"><Search :size="16" /><input v-model="kw" class="input" type="search" placeholder="搜姓名或账号" aria-label="搜姓名或账号" /></div>
      </div>
      <div v-if="repo?.readOnly" class="notice"><Lock :size="16" />这个仓库已设为只读：不管下面怎么设，所有人都只能看，不能改。</div>
      <div v-if="repo && !repo.enable" class="notice"><Lock :size="16" />这个仓库已停用，现在谁都不能访问。</div>
      <div v-if="data.all !== 'no' && !data.loading" class="notice"><Lock :size="16" />这个仓库默认所有账号都“{{ levelText(data.all) }}”，新来的人也一样。可以到“仓库”的设置里改。</div>
      <div v-if="goneRows.length" class="notice"><Lock :size="16" /><span>有 {{ goneRows.length }} 处权限设在已改名或删除的目录上，现在不起作用。</span><span class="sp" /><button class="btn sm" @click="showGone = true">查看</button></div>
      <div v-if="data.err" class="card empty"><h2>没有读到这个仓库</h2><p>{{ data.err }}</p><button class="btn" @click="load()">重试</button></div>
      <div v-else class="card tbl" :class="{ loading: data.loading }">
        <table>
          <thead>
            <tr>
              <th class="first">人员</th>
              <th v-for="c in cols" :key="c" :class="{ root: c === '/' }">
                <button :title="`查看谁能访问 ${dirName(c)}`" @click="openDir(c)">
                  <small v-if="c !== '/'">{{ splitName(c.slice(1)).no || '·' }}</small><span>{{ c === '/' ? '整个仓库' : splitName(c.slice(1)).name.replace(/_/g, ' ') }}</span>
                </button>
              </th>
            </tr>
          </thead>
          <tbody v-for="g in groups" :key="g.role?.id || 'none'">
            <tr class="role">
              <td class="first">
                <div class="rl">
                  <button class="fold" :aria-expanded="!folded.has(g.role?.id || '')" :aria-label="`展开或收起 ${g.role?.name || '没有角色'}`" @click="folded.has(g.role?.id || '') ? folded.delete(g.role?.id || '') : folded.add(g.role?.id || '')">
                    <component :is="folded.has(g.role?.id || '') ? ChevronRight : ChevronDown" :size="16" />
                  </button>
                  <button v-if="g.role" class="nm" @click="who = { t: 'role', id: g.role.id, name: '角色“' + g.role.name + '”' }"><b>{{ g.role.name }}</b><small>{{ g.users.length }} 人</small></button>
                  <span v-else class="nm"><b>没有角色</b><small>{{ g.users.length }} 人</small></span>
                </div>
              </td>
              <td v-for="c in cols" :key="c">
                <button v-if="g.role" class="cell" :title="tip('role', g.role.id, c)" :aria-label="`${g.role.name} ${dirName(c)} ${levelText(eff('role', g.role.id, c))}`" @click="open($event, 'role', g.role.id, c)">
                  <LevelBadge mini :level="eff('role', g.role.id, c)" :strong="!!own('role', g.role.id, c)" :changed="isChanged('role', g.role.id, c)" />
                  <i v-if="deeper[keyOf('role', g.role.id, c)]" class="dp" :title="`下级目录还有 ${deeper[keyOf('role', g.role.id, c)]} 处单独设置`">+{{ deeper[keyOf('role', g.role.id, c)] }}</i>
                </button>
              </td>
            </tr>
            <template v-if="!folded.has(g.role?.id || '')">
              <tr v-for="u in g.users" :key="u.id">
                <td class="first">
                  <button class="person" @click="who = { t: 'user', id: u.id, user: u, name: showName(u) }"><Avatar :user="u" :size="26" /><span><b>{{ showName(u) }}</b><small v-if="u.trueName">{{ u.name }}</small></span></button>
                </td>
                <td v-for="c in cols" :key="c">
                  <button class="cell" :title="tip('user', u.id, c, u)" :aria-label="`${showName(u)} ${dirName(c)} ${levelText(eff('user', u.id, c, u))}`" @click="open($event, 'user', u.id, c, u)">
                    <LevelBadge mini :level="eff('user', u.id, c, u)" :strong="!!own('user', u.id, c)" :changed="isChanged('user', u.id, c)" />
                    <i v-if="deeper[keyOf('user', u.id, c)]" class="dp" :title="`下级目录还有 ${deeper[keyOf('user', u.id, c)]} 处单独设置`">+{{ deeper[keyOf('user', u.id, c)] }}</i>
                  </button>
                </td>
              </tr>
            </template>
          </tbody>
        </table>
        <div v-if="!groups.length" class="empty"><h2>没有找到人</h2><p>换个关键词，或取消“只看单独设过的人”。</p></div>
      </div>
      <div class="legend small sub">
        <span><LevelBadge mini level="rw" strong /><LevelBadge mini level="r" strong /><LevelBadge mini level="no" strong />有底色：在这里单独设过</span>
        <span class="ics"><LevelBadge mini level="rw" /><LevelBadge mini level="r" /><LevelBadge mini level="no" />没底色：跟着角色或上级走</span>
        <span class="sp" /><span>点人名设更细的目录，点列名看谁能访问</span>
      </div>
    </template>

    <div v-if="changes.length" class="savebar">
      <b>{{ changes.length }} 处修改</b><span class="sub">还没生效</span><span class="sp" />
      <button class="btn" @click="data.now = { ...data.base }"><Undo2 :size="15" />全部撤销</button>
      <button class="btn main" @click="review = true">检查并保存</button>
    </div>

    <Modal v-if="who" drawer :title="who.name" :sub="`${repo!.name} 的目录权限`" @close="who = null">
      <DirTree :repo-id="repo!.id" :t="who.t" :id="who.id" :user="who.user" path="/" :names="data.dirs" />
      <LevelMenu v-if="menu" :key="keyOf(menu.t, menu.id, menu.path)" :anchor="menu.anchor" :title="nameOf(menu.t, menu.id) + ' · ' + dirName(menu.path)" :value="own(menu.t, menu.id, menu.path) ?? null" :inherit="inherited(data.now, data.all, menu.t, menu.id, menu.path, menu.user)" @pick="pick" @close="menu = null" />
      <template #foot><span class="sub small ft">改完关掉这里，再点页面下方“检查并保存”。</span><button class="btn main" @click="who = null">好了</button></template>
    </Modal>

    <Modal v-if="dir" drawer title="谁能访问" @close="dir = null">
      <div class="crumbs"><template v-for="(c, i) in crumbs" :key="c.p"><ChevronRight v-if="i" :size="14" /><button @click="openDir(c.p)">{{ c.n }}</button></template></div>
      <details v-if="kids.length" class="kids"><summary><FolderTree :size="15" />进入下级目录（{{ kids.length }}）</summary><div><button v-for="k in kids" :key="k" @click="openDir((dir === '/' ? '' : dir) + '/' + k)">{{ k }}</button></div></details>
      <section v-for="b in byLevel" :key="b.l">
        <h3><LevelBadge :level="b.l" strong /><span class="sub">{{ b.users.length }} 人</span></h3>
        <div v-for="u in b.users" :key="u.id" class="pr">
          <Avatar :user="u" :size="26" /><span>{{ showName(u) }}</span>
          <button class="cell" :aria-label="`修改 ${showName(u)} 的权限`" @click="open($event, 'user', u.id, dir!, u)"><LevelBadge :level="b.l" :strong="!!own('user', u.id, dir!)" :changed="isChanged('user', u.id, dir!)" /></button>
        </div>
        <p v-if="!b.users.length" class="sub small">没有人</p>
      </section>
      <LevelMenu v-if="menu" :key="keyOf(menu.t, menu.id, menu.path)" :anchor="menu.anchor" :title="nameOf(menu.t, menu.id) + ' · ' + dirName(menu.path)" :value="own(menu.t, menu.id, menu.path) ?? null" :inherit="inherited(data.now, data.all, menu.t, menu.id, menu.path, menu.user)" @pick="pick" @close="menu = null" />
    </Modal>

    <LevelMenu v-if="menu && !who && !dir" :key="keyOf(menu.t, menu.id, menu.path)" :anchor="menu.anchor" :title="nameOf(menu.t, menu.id) + ' · ' + dirName(menu.path)" :value="own(menu.t, menu.id, menu.path) ?? null" :inherit="inherited(data.now, data.all, menu.t, menu.id, menu.path, menu.user)" @pick="pick" @close="menu = null" />

    <Modal v-if="review" :title="`确认 ${changes.length} 处修改`" :sub="repo!.name + '，保存后马上生效'" :width="620" :locked="saving" @close="review = false">
      <div class="rv">
        <div v-for="c in changes" :key="keyOf(c.type, c.id, c.path)">
          <span class="a"><Users v-if="c.type === 'role'" :size="15" /><b>{{ nameOf(c.type, c.id) }}</b></span>
          <span class="p" :title="c.path">{{ c.path === '/' ? '整个仓库' : c.path.slice(1) }}</span>
          <span class="v"><small>{{ c.old ? levelText(c.old) : '跟随' }}</small><ChevronRight :size="14" /><LevelBadge v-if="c.level" :level="c.level" strong /><span v-else class="tag">跟随</span></span>
        </div>
      </div>
      <template #foot><button class="btn" :disabled="saving" @click="review = false">再改改</button><button class="btn main" :disabled="saving || data.loading || !!data.err" @click="save">{{ saving ? '正在保存…' : '保存并生效' }}</button></template>
    </Modal>
    <Modal v-if="showGone" title="已改名或删除的目录" sub="如果目录是改了名，请先给新目录设好权限，再清掉这些旧设置" :width="620" @close="showGone = false">
      <div class="rv"><div v-for="[t, id, p] in goneRows" :key="keyOf(t, id, p)"><span class="a"><b>{{ nameOf(t, id) }}</b></span><span class="p" :title="p">{{ p.slice(1) }}</span><LevelBadge :level="data.now[keyOf(t, id, p)]" strong /></div></div>
      <template #foot><button class="btn" @click="showGone = false">先留着</button><button class="btn main" @click="clearGone">清掉这些设置</button></template>
    </Modal>
    <Modal v-if="next" title="修改还没保存" :width="400" @close="next = null">
      <p>切换仓库会丢掉刚才的 {{ changes.length }} 处修改。</p>
      <template #foot><button class="btn" @click="repo = next!; next = null; load()">不保存，切换</button><button class="btn main" @click="next = null">留下继续</button></template>
    </Modal>
  </div>
</template>

<style scoped>
.pg { display: flex; flex-direction: column; min-height: 100%; max-height: 100%; padding-bottom: 20px }
.only { display: flex; align-items: center; gap: 6px; cursor: pointer }
.tbl { --hh: 66px; flex: 0 1 auto; min-height: 220px; overflow: auto; scroll-padding: 110px 8px 8px 184px; transition: opacity .15s }
.loading { opacity: .5 }
table { border-collapse: separate; border-spacing: 0; min-width: 100% }
th { position: sticky; top: 0; z-index: 4; height: var(--hh); padding: 0 1px; border-bottom: 1px solid var(--line); background: #fff; font-weight: 500; vertical-align: bottom }
th button { display: flex; flex-direction: column; justify-content: flex-end; width: 100%; min-width: 66px; height: calc(var(--hh) - 1px); padding: 0 2px 8px; border: 0; background: none; color: var(--ink); font-size: 12.5px; line-height: 1.3 }
th button:hover { color: var(--main) }
th button span { display: -webkit-box; max-width: 84px; margin: 0 auto; overflow: hidden; overflow-wrap: anywhere; text-wrap: balance; -webkit-line-clamp: 2; -webkit-box-orient: vertical }
th small { color: var(--faint); font-size: 11px }
th.root { background: #fbfcfe } td:nth-child(2) { background: #fbfcfe }
.first { position: sticky; left: 0; z-index: 1; min-width: 176px; background: #fff; border-right: 1px solid var(--line); text-align: left }
th.first { z-index: 5; padding: 10px 14px 9px; color: var(--sub); font-size: 13px }
td { padding: 2px 1px; border-bottom: 1px solid var(--line2); text-align: center }
td.first { padding: 0 8px }
tr:hover td { background: #f8fafd }
.role td, .role:hover td { position: sticky; top: var(--hh); z-index: 2; background: #f3f6fa; border-bottom-color: var(--line) }
.role td.first { z-index: 3 }
.rl { display: flex; align-items: center }
.fold { display: grid; place-items: center; width: 24px; height: 28px; padding: 0; border: 0; background: none; color: var(--sub) }
.nm { display: flex; align-items: baseline; gap: 7px; padding: 6px 4px; border: 0; background: none }
.nm b { color: var(--ink); font-weight: 650 } .nm small { color: var(--sub) }
button.nm:hover b { color: var(--main) }
.person { display: flex; align-items: center; gap: 10px; width: 100%; padding: 4px 4px 4px 14px; border: 0; background: none; text-align: left; line-height: 1.22 }
.person b { display: block; color: var(--ink); font-weight: 550 } .person small { color: var(--faint); font-size: 12px }
.person:hover b { color: var(--main) }
.cell { position: relative; padding: 2px; border: 0; border-radius: 9px; background: none }
.cell:hover, .cell:focus-visible { background: #e4eaf4 }
.tbl .cell:hover::after, .tbl .cell:focus-visible::after { content: ""; position: absolute; right: 4px; top: 50%; width: 5px; height: 5px; margin-top: -5px; border: solid var(--sub); border-width: 0 1.5px 1.5px 0; transform: rotate(45deg) }
.dp { position: absolute; right: -5px; top: -3px; padding: 0 5px; border-radius: 8px; background: var(--main); color: #fff; font-style: normal; font-weight: 600; font-size: 10.5px; line-height: 16px }
.legend { display: flex; align-items: center; flex-wrap: wrap; gap: 6px 26px; margin-top: 12px }
.legend > span { display: flex; align-items: center; gap: 4px } .legend .lv:last-of-type { margin-right: 5px } .legend .lv { min-width: 0 }
.savebar { position: sticky; bottom: 0; display: flex; align-items: center; gap: 12px; margin-top: 14px; padding: 12px 14px 12px 18px; border-radius: 12px; background: #fff; border: 1px solid #c9d5f5; box-shadow: var(--sh2) }
.savebar b { color: var(--ink) }
.ft { flex: 1; align-self: center }
.crumbs { display: flex; flex-wrap: wrap; align-items: center; gap: 2px; margin-bottom: 10px }
.crumbs button { padding: 2px 4px; border: 0; background: none; color: var(--main) }
.crumbs button:last-child { color: var(--ink); font-weight: 600 }
.kids { margin-bottom: 14px; border: 1px solid var(--line); border-radius: 10px }
.kids summary { display: flex; align-items: center; gap: 7px; padding: 8px 12px; cursor: pointer }
.kids div { display: flex; flex-direction: column; max-height: 220px; overflow: auto; padding: 0 6px 6px }
.kids div button { padding: 5px 8px; border: 0; border-radius: 6px; background: none; text-align: left }
.kids div button:hover { background: #f1f4f9 }
section { margin-bottom: 18px }
h3 { display: flex; align-items: center; gap: 8px; margin-bottom: 4px; font-size: 13px; font-weight: 500 }
.pr { display: flex; align-items: center; gap: 10px; padding: 4px 0; border-bottom: 1px solid var(--line2) }
.pr span:nth-child(2) { flex: 1 }
.rv { border: 1px solid var(--line); border-radius: 10px; max-height: 52vh; overflow: auto }
.rv > div { display: grid; grid-template-columns: 150px 1fr auto; align-items: center; gap: 12px; padding: 7px 12px; border-bottom: 1px solid var(--line2) }
.rv > div:last-child { border: 0 }
.a { display: flex; align-items: center; gap: 6px } .a b { color: var(--ink); font-weight: 600 }
.p { overflow: hidden; text-overflow: ellipsis; white-space: nowrap }
.v { display: flex; align-items: center; gap: 5px; color: var(--sub) }
</style>
