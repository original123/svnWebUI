<script setup lang="ts">
import { computed, onMounted, ref, shallowRef, watch, type Component } from 'vue'
import { ClipboardList, FolderKanban, Grid3x3, HardDrive, History, KeyRound, LogOut, Settings, UserRound, Users } from '@lucide/vue'
import { api, loadPeople, loadRepos, run, store, type Me } from './api'
import Avatar from './ui/Avatar.vue'
import Creds from './ui/Creds.vue'
import Modal from './ui/Modal.vue'
import Login from './views/Login.vue'
import Perm from './views/Perm.vue'
import People from './views/People.vue'
import Owners from './views/Owners.vue'
import Repos from './views/Repos.vue'
import Logs from './views/Logs.vue'
import Service from './views/Service.vue'
import Mine from './views/Mine.vue'
import { guard } from './guard'

const NAV: { k: string; t: string; i: Component; c: Component; admin?: boolean }[] = [
  { k: 'perm', t: '目录权限', i: Grid3x3, c: Perm, admin: true },
  { k: 'people', t: '人员与角色', i: Users, c: People, admin: true },
  { k: 'owners', t: '项目负责人', i: FolderKanban, c: Owners, admin: true },
  { k: 'repos', t: '仓库', i: HardDrive, c: Repos, admin: true },
  { k: 'logs', t: '记录', i: History, c: Logs, admin: true },
  { k: 'service', t: '服务设置', i: Settings, c: Service, admin: true },
  { k: 'mine', t: '我的 SVN', i: UserRound, c: Mine },
]
const boot = shallowRef<{ setup: boolean; setupFile: string; version: string; user?: Me } | null>(null)
const failed = ref('')
const tab = ref(location.hash.slice(2))
const pending = ref<string | null>(null)
const navs = computed(() => NAV.filter((n) => !n.admin || store.me?.admin))
const cur = computed(() => navs.value.find((n) => n.k === tab.value) || navs.value[0])

async function start() {
  failed.value = ''
  try {
    boot.value = await api('boot')
    if (boot.value!.user?.admin) await Promise.all([loadPeople(), loadRepos()])
    store.me = boot.value!.user || null
  } catch (e) {
    failed.value = (e as Error).message
  }
}
function go(k: string) {
  if (k === cur.value.k) return
  if (guard.dirty) pending.value = k
  else tab.value = k
}
function leave() {
  guard.dirty = false
  const k = pending.value!
  pending.value = null
  if (k === '!logout') logout()
  else tab.value = k
}
async function logout() {
  if (guard.dirty) { pending.value = '!logout'; return }
  // 没退成功就留在原页面，免得以为已经退出
  if (await run(() => api('logout', {}))) store.me = null
}
watch(tab, (k) => history.replaceState(null, '', '#/' + k))
addEventListener('hashchange', () => { const k = location.hash.slice(2); if (k !== tab.value) go(k) })
addEventListener('beforeunload', (e) => { if (guard.dirty) e.preventDefault() })
onMounted(start)
</script>

<template>
  <div v-if="failed" class="empty"><h2>页面打不开</h2><p>{{ failed }}</p><button class="btn" @click="start">重试</button></div>
  <Login v-else-if="boot && !store.me" :setup="boot.setup" :file="boot.setupFile" @done="start" />
  <div v-else-if="store.me" class="shell">
    <aside>
      <div class="logo"><ClipboardList :size="20" />SVN 管理</div>
      <nav aria-label="主导航">
        <button v-for="n in navs" :key="n.k" :class="{ on: n.k === cur.k }" :aria-current="n.k === cur.k ? 'page' : undefined" @click="go(n.k)">
          <component :is="n.i" :size="17" /><span>{{ n.t }}</span>
        </button>
      </nav>
      <div class="me">
        <Avatar :user="store.me" :size="30" />
        <div class="nm"><b>{{ store.me.trueName }}</b><small>{{ store.me.admin ? '管理员' : store.me.name }}</small></div>
        <button class="btn ghost icon" title="退出登录" aria-label="退出登录" @click="logout"><LogOut :size="16" /></button>
      </div>
    </aside>
    <main>
      <div v-if="store.me.weak && cur.k !== 'mine'" class="notice top"><KeyRound :size="17" />你的密码太简单，请尽快换一个。<button class="btn sm" @click="go('mine')">去修改</button></div>
      <component :is="cur.c" :key="cur.k" />
    </main>
  </div>
  <Modal v-if="pending" title="修改还没保存" :width="400" @close="pending = null">
    <p>现在离开，刚才改的权限不会生效。</p>
    <template #foot><button class="btn" @click="leave">不保存，离开</button><button class="btn main" @click="pending = null">留下继续</button></template>
  </Modal>
  <Creds v-if="store.creds" />
  <Teleport v-if="store.toast" to="body">
    <div class="toast" popover="manual" :class="{ bad: store.toast.bad }" role="status" :ref="(e: any) => e?.showPopover?.()">{{ store.toast.text }}</div>
  </Teleport>
</template>

<style scoped>
.shell { display: grid; grid-template-columns: 208px minmax(0, 1fr); height: 100% }
aside { display: flex; flex-direction: column; padding: 18px 12px 12px; background: #fff; border-right: 1px solid var(--line) }
.logo { display: flex; align-items: center; gap: 9px; padding: 0 10px 18px; color: var(--ink); font-size: 16px; font-weight: 650 }
.logo svg { color: var(--main) }
nav { display: flex; flex-direction: column; gap: 2px; flex: 1 }
nav button { display: flex; align-items: center; gap: 10px; height: 38px; padding: 0 10px; border: 0; border-radius: 8px; background: none; color: var(--text); text-align: left }
nav button svg { color: var(--sub) }
nav button:hover { background: #f3f5f9 }
nav button.on { background: var(--main-l); color: var(--main-d); font-weight: 600 }
nav button.on svg { color: var(--main) }
.me { display: flex; align-items: center; gap: 9px; padding: 12px 4px 0 8px; border-top: 1px solid var(--line) }
.nm { flex: 1; min-width: 0; line-height: 1.3 }
.nm b, .nm small { display: block; overflow: hidden; text-overflow: ellipsis; white-space: nowrap }
.nm b { color: var(--ink); font-weight: 600 }
.nm small { color: var(--sub) }
main { overflow: auto }
.top { margin: 16px 28px -8px }
@media (max-width: 900px) {
  .shell { grid-template-columns: 1fr; grid-template-rows: auto 1fr }
  aside { flex-direction: row; align-items: center; padding: 8px 12px; border-right: 0; border-bottom: 1px solid var(--line); overflow-x: auto }
  .logo, .nm { display: none }
  nav { flex-direction: row }
  nav button { white-space: nowrap }
  .me { padding: 0; border: 0 }
}
</style>
<style>
.toast { position: fixed; inset: 18px auto auto 50%; margin: 0; transform: translateX(-50%); max-width: calc(100vw - 32px); padding: 10px 18px; border: 0; border-radius: 10px; background: #16202e; color: #fff; box-shadow: var(--sh2) }
.toast.bad { background: #9d2f24 }
</style>
