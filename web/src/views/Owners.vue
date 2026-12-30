<script setup lang="ts">
import { computed, ref } from 'vue'
import { Search, UserRoundPlus } from '@lucide/vue'
import { api, run, showName, splitName, store, toast, userById } from '../api'
import Avatar from '../ui/Avatar.vue'
import Modal from '../ui/Modal.vue'

interface Item { name: string; path: string; owner: string; members: string[]; status: string }
const repos = computed(() => store.repos.filter((r) => r.exists))
const saved = sessionStorage.getItem('repo')
const repoId = ref((repos.value.find((r) => r.id === saved) || repos.value.find((r) => r.enable && !r.readOnly) || repos.value[0])?.id || '')
const tops = ref<{ name: string; items: Item[] }[]>([]), loading = ref(false), kw = ref(''), only = ref('all'), edit = ref<Item | null>(null)
const ST: Record<string, string> = { '': '未填', doing: '在做', keep: '维护', done: '历史' }
const act = computed(() => store.users.filter((u) => u.active))
async function load() {
  if (!repoId.value) return
  const id = repoId.value
  sessionStorage.setItem('repo', id)
  // 先清空，避免把上一个仓库的项目存到这个仓库
  tops.value = []
  edit.value = null
  loading.value = true
  await run(async () => { const j = await api('owners?repoId=' + id); if (repoId.value === id) tops.value = j.tops })
  if (repoId.value === id) loading.value = false
}
load()
const all = computed(() => tops.value.flatMap((t) => t.items))
/** 没填负责人，或负责人已停用 */
const lack = (i: Item) => i.status === 'doing' && !act.value.some((u) => u.id === i.owner)
const none = computed(() => all.value.filter(lack).length)
const shown = computed(() => {
  const q = kw.value.trim().toLowerCase()
  return tops.value.map((t) => ({ ...t, items: t.items.filter((i) => (only.value === 'all' || (only.value === 'none' ? lack(i) : i.status === only.value)) && (!q || [t.name, i.name, ...[i.owner, ...i.members].map((x) => showName(userById(x)))].join(' ').toLowerCase().includes(q))) })).filter((t) => t.items.length)
})
let queue = Promise.resolve()
/** 一个一个存，连续勾选时不会互相覆盖 */
function save(i: Item, patch: () => Partial<Item>) {
  const id = repoId.value
  return (queue = queue.then(() => save1(id, i, patch())))
}
async function save1(id: string, i: Item, patch: Partial<Item>) {
  const old = { ...i }
  Object.assign(i, patch)
  if (await run(() => api('owners/save', { repoId: id, path: i.path, owner: i.owner, members: i.members, status: i.status }))) toast('已保存')
  else Object.assign(i, old)
}
function pick(i: Item, k: 'owner' | 'status', e: Event) {
  const v = (e.target as HTMLSelectElement).value
  save(i, () => ({ [k]: v }))
}
function toggle(id: string) {
  const i = edit.value!
  save(i, () => ({ members: i.members.includes(id) ? i.members.filter((x) => x !== id) : [...i.members, id] }))
}
</script>

<template>
  <div class="page">
    <div class="head"><div class="t"><h1>项目负责人</h1><p>每个项目定一个负责人，由负责人保证资料放对位置。这里只做登记，不影响权限。</p></div></div>
    <div class="bar">
      <div v-if="repos.length > 1" class="seg"><button v-for="r in repos" :key="r.id" :class="{ on: r.id === repoId }" @click="repoId = r.id; load()">{{ r.name }}</button></div>
      <div class="seg"><button :class="{ on: only === 'all' }" @click="only = 'all'">全部</button><button :class="{ on: only === 'doing' }" @click="only = 'doing'">在做</button><button :class="{ on: only === 'none' }" @click="only = 'none'">缺负责人 {{ none || '' }}</button></div>
      <span class="sp" /><div class="search"><Search :size="16" /><input v-model="kw" class="input" type="search" placeholder="搜项目或人" aria-label="搜项目或人" /></div>
    </div>
    <p v-if="loading" class="sub">正在读取…</p>
    <div v-else-if="!shown.length" class="card empty"><h2>{{ all.length ? '没有符合条件的项目' : '这个仓库还没有项目目录' }}</h2><p v-if="!all.length">第二级目录会自动显示成项目。</p></div>
    <section v-for="t in shown" :key="t.name">
      <div class="row hd"><h2>{{ splitName(t.name).name.replace(/_/g, ' ') }}<small>{{ t.items.length }}</small></h2><span>负责人</span><span>参与人</span><span>状态</span></div>
      <div class="card">
        <div v-for="i in t.items" :key="i.path" class="row">
          <span class="no mono">{{ splitName(i.name).no }}</span><b :title="i.path">{{ splitName(i.name).name.replace(/_/g, ' ') }}</b>
          <select class="input" :class="{ nil: !i.owner }" :value="i.owner" :aria-label="i.name + ' 负责人'" @change="pick(i, 'owner', $event)">
            <option value="">指定负责人</option><option v-for="u in act" :key="u.id" :value="u.id">{{ showName(u) }}</option>
            <option v-if="i.owner && !act.some((u) => u.id === i.owner)" :value="i.owner">{{ showName(userById(i.owner)) || '已删除' }}（已停用）</option>
          </select>
          <button class="mb" :aria-label="i.name + ' 参与人'" @click="edit = i"><template v-if="i.members.length"><Avatar v-for="m in i.members.slice(0, 4)" :key="m" :user="userById(m) || { name: '?', trueName: '' }" :size="26" :title="showName(userById(m))" /><small v-if="i.members.length > 4">+{{ i.members.length - 4 }}</small></template><span v-else class="ad"><UserRoundPlus :size="15" />参与人</span></button>
          <select class="input st" :class="i.status" :value="i.status" :aria-label="i.name + ' 状态'" @change="pick(i, 'status', $event)"><option v-for="(v, k) in ST" :key="k" :value="k">{{ v }}</option></select>
        </div>
      </div>
    </section>
    <Modal v-if="edit" title="参与人" :sub="edit.name" :width="420" @close="edit = null">
      <label v-for="u in act" :key="u.id" class="ck"><input type="checkbox" :checked="edit.members.includes(u.id)" @change="toggle(u.id)" /><Avatar :user="u" :size="26" />{{ showName(u) }}</label>
      <template #foot><button class="btn main" @click="edit = null">好了</button></template>
    </Modal>
  </div>
</template>

<style scoped>
section { margin-bottom: 22px }
h2 { font-size: 15px } .row.hd { padding: 0 14px 6px 0; border: 0 } .hd h2 { grid-column: span 2 } .hd span { padding-left: 7px; color: var(--faint); font-size: 12px } h2 small { margin-left: 7px; color: var(--faint); font-weight: 500 }
.row { display: grid; grid-template-columns: 34px minmax(160px, 1fr) 150px 170px 88px; align-items: center; gap: 12px; padding: 7px 14px; border-bottom: 1px solid var(--line2) }
.row:last-child { border: 0 }
.no { color: var(--faint); font-size: 12px } .row b { color: var(--ink); font-weight: 550; overflow: hidden; text-overflow: ellipsis; white-space: nowrap }
.row .input { height: 32px; padding: 0 6px }
.nil { color: var(--faint); border-style: dashed }
.st { border-color: transparent; background: none; color: var(--sub) } .st.doing { color: var(--rw) }
.mb { display: flex; align-items: center; height: 32px; padding: 0 4px; border: 0; border-radius: 8px; background: none }
.mb:hover { background: #f1f4f9 } .mb { gap: 4px } .mb small { color: var(--sub) }
.ad { display: flex; align-items: center; gap: 5px; color: var(--faint); font-size: 13px }
@media (max-width: 900px) {
  .row { grid-template-columns: 26px minmax(0, 1fr) 84px } .hd span { display: none }
  .row > .input:not(.st) { grid-column: 1 / 3; grid-row: 2 } .row > .mb { grid-column: 3; grid-row: 2; overflow: hidden } .row > .st { grid-column: 3; grid-row: 1 }
}
.ck { display: flex; align-items: center; gap: 10px; padding: 7px 4px; border-bottom: 1px solid var(--line2); cursor: pointer }
</style>
