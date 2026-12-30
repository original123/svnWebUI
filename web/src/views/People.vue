<script setup lang="ts">
import { computed, reactive, ref } from 'vue'
import { KeyRound, Pencil, Plus, Search, ShieldAlert, Trash2, UserPlus } from '@lucide/vue'
import { api, loadPeople, run, showName, store, type Cred, type Role, type User } from '../api'
import Avatar from '../ui/Avatar.vue'
import Modal from '../ui/Modal.vue'

const kw = ref(''), show = ref('on'), busy = ref(false)
const add = ref(false), edit = ref<User | null>(null), role = ref<Partial<Role> | null>(null)
const ask = ref<{ title: string; text: string; ok: string; danger?: boolean; go: () => Promise<unknown> } | null>(null)
const f = reactive({ many: false, name: '', trueName: '', text: '', roleId: '', admin: false })
const count = computed(() => store.users.filter((u) => u.active).length)
const weak = computed(() => store.users.filter((u) => u.weak))
const list = computed(() => store.users.filter((u) => u.active === (show.value === 'on') && (u.name + u.trueName).toLowerCase().includes(kw.value.trim().toLowerCase())))
const roleName = (u: User) => store.roles.find((r) => r.id === u.roles[0])?.name

async function act(fn: () => Promise<unknown>, done?: string) {
  busy.value = true
  const ok = await run(fn, done)
  if (ok) await run(loadPeople)
  busy.value = false
  return ok
}
function openAdd() {
  Object.assign(f, { many: false, name: '', trueName: '', text: '', roleId: store.roles[0]?.id || '' })
  add.value = true
}
/** 每行一个人：姓名 账号，顺序不限 */
const lines = computed(() => f.text.split('\n').map((l) => l.trim()).filter(Boolean).map((l) => {
  const p = l.split(/[\s,，;；]+/), i = p.findIndex((x) => /^[A-Za-z0-9][A-Za-z0-9_.-]*$/.test(x))
  return { name: i < 0 ? '' : p[i], trueName: p.filter((_, k) => k !== i).join(' '), raw: l }
}))
const badLine = computed(() => lines.value.find((l) => !l.name))
async function create() {
  const items = f.many ? lines.value.map(({ name, trueName }) => ({ name, trueName })) : [{ name: f.name, trueName: f.trueName }]
  if (await act(async () => { const l = await api<Cred[]>('users/create', { roleId: f.roleId, items }); store.creds = { title: `已新建 ${l.length} 个账号`, list: l } })) add.value = false
}
function openEdit(u: User) {
  Object.assign(f, { trueName: u.trueName, roleId: u.roles[0] || '', admin: u.admin })
  edit.value = u
}
async function saveEdit() {
  if (await act(() => api('users/save', { id: edit.value!.id, trueName: f.trueName, roleId: f.roleId, admin: f.admin }), '已保存')) edit.value = null
}
const reset = (us: User[]) => (ask.value = {
  title: us.length > 1 ? `给 ${us.length} 个人换新密码？` : `重设 ${showName(us[0])} 的密码？`, text: '旧密码马上失效，需要把新密码发给本人。', ok: '重设密码',
  go: async () => { store.creds = { title: '新密码', list: await api<Cred[]>('users/reset', { ids: us.map((u) => u.id) }) } },
})
const off = (u: User) => (ask.value = { title: `停用 ${showName(u)}？`, text: '马上不能再登录 SVN 和这个页面。权限设置会保留，以后可以重新启用。', ok: '停用', danger: true, go: () => api('users/state', { id: u.id, active: false }) })
const on = (u: User) => act(async () => { store.creds = { title: `${showName(u)} 已启用`, list: await api<Cred[]>('users/state', { id: u.id, active: true }) } })
const del = (u: User) => (ask.value = { title: `彻底删除 ${showName(u)}？`, text: '权限设置和项目负责人登记会一起清掉，不能恢复。以前提交的文件和记录不受影响。', ok: '删除', danger: true, go: () => api('users/delete', { id: u.id }) })
async function confirm() { if (await act(ask.value!.go)) ask.value = null }
async function saveRole() { if (await act(() => api('roles/save', { id: role.value!.id || '', name: role.value!.name }), '已保存')) role.value = null }
const delRole = (r: Role) => (ask.value = { title: `删除角色“${r.name}”？`, text: '这个角色的权限设置会一起删掉。', ok: '删除', danger: true, go: async () => { await api('roles/delete', { id: r.id }); role.value = null } })
</script>

<template>
  <div class="page">
    <div class="head">
      <div class="t"><h1>人员与角色</h1><p>在用 {{ count }} 人。每个人选一个角色，权限就跟着角色走。</p></div>
      <button class="btn main" @click="openAdd"><UserPlus :size="16" />新建账号</button>
    </div>
    <div v-if="weak.length" class="notice"><ShieldAlert :size="17" /><span><b>{{ weak.length }} 个人的密码太简单</b>：不到 10 位，或包含账号名。</span><span class="sp" /><button class="btn sm" @click="reset(weak)">全部换新密码</button></div>
    <div class="roles">
      <button v-for="r in store.roles" :key="r.id" class="card" @click="role = { ...r }"><b>{{ r.name }}</b><span class="sub">{{ store.users.filter((u) => u.active && u.roles[0] === r.id).length }} 人</span><Pencil :size="14" /></button>
      <button class="card new" @click="role = { name: '' }"><Plus :size="16" />新建角色</button>
    </div>
    <div class="bar">
      <div class="seg"><button :class="{ on: show === 'on' }" @click="show = 'on'">在用</button><button :class="{ on: show === 'off' }" @click="show = 'off'">已停用 {{ store.users.length - count || '' }}</button></div>
      <span class="sp" />
      <div class="search"><Search :size="16" /><input v-model="kw" class="input" type="search" placeholder="搜姓名或账号" aria-label="搜姓名或账号" /></div>
    </div>
    <div class="card">
      <table v-if="list.length" class="list">
        <thead><tr><th>姓名</th><th>账号</th><th>角色</th><th>密码</th><th /></tr></thead>
        <tbody>
          <tr v-for="u in list" :key="u.id" :class="{ off: !u.active }">
            <td><div class="u"><Avatar :user="u" /><b>{{ showName(u) }}</b><span v-if="u.admin" class="tag blue">页面管理员</span></div></td>
            <td class="mono small">{{ u.name }}</td>
            <td>{{ roleName(u) || '无' }}<span v-if="u.roles.length > 1" class="sub"> 等 {{ u.roles.length }} 个</span></td>
            <td><span v-if="u.weak" class="tag warn">太简单</span><span v-else-if="u.active" class="sub small">正常</span></td>
            <td class="ops">
              <template v-if="u.active">
                <button class="btn sm ghost" @click="openEdit(u)">编辑</button><button class="btn sm ghost" @click="reset([u])"><KeyRound :size="14" />重设密码</button><button class="btn sm ghost" @click="off(u)">停用</button>
              </template>
              <template v-else><button class="btn sm" :disabled="busy" @click="on(u)">重新启用</button><button class="btn sm ghost" :aria-label="'删除 ' + showName(u)" @click="del(u)"><Trash2 :size="14" /></button></template>
            </td>
          </tr>
        </tbody>
      </table>
      <div v-else class="empty"><h2>{{ kw ? '没有找到人' : show === 'on' ? '还没有账号' : '没有停用的账号' }}</h2></div>
    </div>

    <Modal v-if="add" title="新建账号" sub="密码自动生成，建好后显示一次" @close="add = false">
      <form id="fa" @submit.prevent="create">
        <div class="seg mb"><button type="button" :class="{ on: !f.many }" @click="f.many = false">一个人</button><button type="button" :class="{ on: f.many }" @click="f.many = true">批量</button></div>
        <template v-if="!f.many">
          <label class="field"><span>姓名</span><input v-model.trim="f.trueName" class="input" maxlength="30" autofocus /></label>
          <label class="field"><span>账号</span><input v-model.trim="f.name" class="input mono" required maxlength="32" pattern="[A-Za-z0-9][A-Za-z0-9_.\-]+" title="2 到 32 位字母、数字、点、横线或下划线" autocapitalize="off" spellcheck="false" /><small>一般用姓名拼音，建好后不能改</small></label>
        </template>
        <label v-else class="field"><span>名单</span><textarea v-model="f.text" class="input" rows="8" required placeholder="张三 zhangsan&#10;李四 lisi" /><small :class="{ bad: badLine }">{{ badLine ? `“${badLine.raw}”这一行没有账号` : `每行一个人，写姓名和账号。现在共 ${lines.length} 人` }}</small></label>
        <label class="field"><span>角色</span><select v-model="f.roleId" class="input"><option value="">先不选角色</option><option v-for="r in store.roles" :key="r.id" :value="r.id">{{ r.name }}</option></select></label>
      </form>
      <template #foot><button class="btn" @click="add = false">取消</button><button class="btn main" form="fa" :disabled="busy || (f.many && (!lines.length || !!badLine))">新建</button></template>
    </Modal>
    <Modal v-if="edit" :title="'编辑 ' + showName(edit)" :sub="'账号 ' + edit.name" @close="edit = null">
      <form id="fe" @submit.prevent="saveEdit">
        <label class="field"><span>姓名</span><input v-model.trim="f.trueName" class="input" maxlength="30" /></label>
        <label class="field"><span>角色</span><select v-model="f.roleId" class="input"><option value="">无</option><option v-for="r in store.roles" :key="r.id" :value="r.id">{{ r.name }}</option></select><small v-if="edit.roles.length > 1 && f.roleId !== edit.roles[0]" class="bad">这个人现在有 {{ edit.roles.length }} 个角色，保存后只留下选中的这一个</small></label>
        <div class="sw"><button type="button" class="switch" role="switch" :aria-checked="f.admin" aria-label="页面管理员" @click="f.admin = !f.admin" /><div><b>页面管理员</b><p class="sub small">能登录这里管理账号和权限。不会因此自动看到限权目录。</p></div></div>
      </form>
      <template #foot><button class="btn" @click="edit = null">取消</button><button class="btn main" form="fe" :disabled="busy">保存</button></template>
    </Modal>
    <Modal v-if="role" :title="role.id ? '编辑角色' : '新建角色'" :width="400" @close="role = null">
      <form id="fr" @submit.prevent="saveRole"><label class="field"><span>角色名称</span><input v-model.trim="role.name" class="input" required maxlength="20" autofocus /><small>建好后到“目录权限”里设这个角色能看什么</small></label></form>
      <template #foot><button v-if="role.id" class="btn danger" @click="delRole(role as Role)">删除</button><span class="sp" /><button class="btn" @click="role = null">取消</button><button class="btn main" form="fr" :disabled="busy">保存</button></template>
    </Modal>
    <Modal v-if="ask" :title="ask.title" :width="420" @close="ask = null">
      <p>{{ ask.text }}</p>
      <template #foot><button class="btn" @click="ask = null">取消</button><button class="btn" :class="ask.danger ? 'danger' : 'main'" :disabled="busy" @click="confirm">{{ ask.ok }}</button></template>
    </Modal>
  </div>
</template>

<style scoped>
.roles { display: flex; flex-wrap: wrap; gap: 10px; margin-bottom: 20px }
.roles button { display: flex; align-items: center; gap: 9px; height: 42px; padding: 0 14px }
.roles button:hover { border-color: #b9c3d1 }
.roles b { color: var(--ink); font-weight: 600 }
.roles svg { color: var(--faint) }
.new { border-style: dashed; box-shadow: none; background: none; color: var(--sub) }
.u { display: flex; align-items: center; gap: 10px }
.u b { color: var(--ink); font-weight: 550 } .off .u b { color: var(--sub) }
.ops { text-align: right; white-space: nowrap }
.mb { margin-bottom: 16px }
.bad { color: var(--no) }
.sw { display: flex; gap: 12px; padding: 12px 0 4px } .sw b { color: var(--ink); font-weight: 550 }
</style>
