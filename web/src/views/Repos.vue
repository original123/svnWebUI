<script setup lang="ts">
import { reactive, ref } from 'vue'
import { Copy, FolderSearch, HardDrive, Plus } from '@lucide/vue'
import { api, copy, LEVELS, loadRepos, run, store, toast, type Level, type Repo } from '../api'
import Modal from '../ui/Modal.vue'

const add = ref(false), name = ref(''), busy = ref(false), edit = ref<Repo | null>(null), rm = ref<Repo | null>(null), typed = ref('')
const f = reactive({ mark: '', enable: true, readOnly: false, all: 'no' as Level })
async function act(fn: () => Promise<unknown>, done?: string) {
  busy.value = true
  const ok = await run(fn, done)
  if (ok) await run(loadRepos)
  busy.value = false
  return ok
}
async function create() { if (await act(() => api('repos/create', { name: name.value }), '仓库已建好，接下来到“目录权限”里设谁能访问')) add.value = false }
const scan = () => act(async () => { const j = await api<{ added: string[]; bad: string[] }>('repos/scan', {}); const t = j.added.length ? '已添加：' + j.added.join('、') : '没有发现新的仓库'; toast(t + (j.bad.length ? '。没有添加：' + j.bad.join('、') : ''), !!j.bad.length) })
function open(r: Repo) { Object.assign(f, { mark: r.mark, enable: r.enable, readOnly: r.readOnly, all: r.all }); edit.value = r }
async function save() {
  // 只提交改过的，避免覆盖别的管理员刚做的设置
  const r = edit.value!, d = Object.fromEntries(Object.entries(f).filter(([k, v]) => v !== r[k as keyof Repo]))
  if (await act(() => api('repos/save', { id: r.id, ...d }), '已保存')) edit.value = null
}
async function remove() { if (await act(() => api('repos/remove', { id: rm.value!.id, confirm: typed.value }), '已移除')) { rm.value = null; edit.value = null } }
</script>

<template>
  <div class="page">
    <div class="head">
      <div class="t"><h1>仓库</h1><p>旧仓库不用删，设为只读就能留着查历史。</p></div>
      <button class="btn" :disabled="busy" title="把已经放到服务器 repo 目录里的仓库加进来" @click="scan"><FolderSearch :size="16" />扫描已有仓库</button>
      <button class="btn main" @click="name = ''; add = true"><Plus :size="16" />新建仓库</button>
    </div>
    <div v-if="!store.repos.length" class="card empty"><h2>还没有仓库</h2><p>新建一个，或把已有仓库放到服务器的 repo 目录后点“扫描已有仓库”。</p></div>
    <div class="grid">
      <article v-for="r in store.repos" :key="r.id" class="card" :class="{ dim: !r.enable }">
        <div class="h"><HardDrive :size="18" /><h2>{{ r.name }}</h2><span v-if="!r.exists" class="tag red">文件不见了</span><span v-else-if="!r.enable" class="tag">已停用</span><span v-else-if="r.readOnly" class="tag warn">只读</span><span v-else class="tag green">使用中</span></div>
        <p class="sub">{{ r.mark || '没有说明' }}</p>
        <div class="url"><code class="mono">{{ r.url }}</code><button class="btn ghost icon" aria-label="复制地址" title="复制地址" @click="copy(r.url, '地址已复制')"><Copy :size="15" /></button></div>
        <footer><span class="sub small">{{ r.rev < 0 ? '读不到版本' : `第 ${r.rev} 版` }}</span><span class="sp" /><button class="btn sm" @click="open(r)">设置</button></footer>
      </article>
    </div>
    <Modal v-if="add" title="新建仓库" :width="420" @close="add = false">
      <form id="fa" @submit.prevent="create"><label class="field"><span>仓库名</span><input v-model.trim="name" class="input mono" required pattern="[A-Za-z0-9][A-Za-z0-9_.\-]*" title="字母、数字、点、横线或下划线" autofocus autocapitalize="off" spellcheck="false" /><small>会出现在地址里，建好后不能改。新仓库默认谁都看不到。</small></label></form>
      <template #foot><button class="btn" @click="add = false">取消</button><button class="btn main" form="fa" :disabled="busy">新建</button></template>
    </Modal>
    <Modal v-if="edit && !rm" :title="edit.name + ' 设置'" @close="edit = null">
      <form id="fe" @submit.prevent="save">
        <label class="field"><span>说明</span><input v-model.trim="f.mark" class="input" maxlength="100" placeholder="例如：2027 年起的项目资料都放这里" /></label>
        <label class="field"><span>没有单独设置的人</span><select v-model="f.all" class="input"><option v-for="l in LEVELS" :key="l.v" :value="l.v">{{ l.t }}</option></select><small>对所有账号生效，建议保持“看不到”，再按角色开权限</small></label>
        <div class="sw"><button type="button" class="switch" role="switch" :aria-checked="f.readOnly" aria-label="设为只读" @click="f.readOnly = !f.readOnly" /><div><b>设为只读</b><p class="sub small">所有人只能看、不能提交。各人的权限设置会保留，取消只读后恢复。</p></div></div>
        <div class="sw"><button type="button" class="switch" role="switch" :aria-checked="f.enable" aria-label="启用" @click="f.enable = !f.enable" /><div><b>启用</b><p class="sub small">关掉后谁都不能访问，文件和设置都保留。</p></div></div>
      </form>
      <template #foot><button class="btn ghost danger" @click="typed = ''; rm = edit">从列表移除</button><span class="sp" /><button class="btn" @click="edit = null">取消</button><button class="btn main" form="fe" :disabled="busy">保存</button></template>
    </Modal>
    <Modal v-if="rm" :title="`移除 ${rm.name}？`" :width="420" @close="rm = null">
      <p>权限设置和负责人登记会清掉，大家马上不能访问。<b>服务器上的仓库文件会保留</b>，以后可以用“扫描已有仓库”加回来，但要重新设权限。</p>
      <label class="field mt"><span>输入仓库名 {{ rm.name }} 确认</span><input v-model.trim="typed" class="input mono" autocomplete="off" /></label>
      <template #foot><button class="btn" @click="rm = null">取消</button><button class="btn danger" :disabled="busy || typed !== rm.name" @click="remove">移除</button></template>
    </Modal>
  </div>
</template>

<style scoped>
.grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(340px, 1fr)); gap: 14px }
article { padding: 18px 18px 14px } .dim { opacity: .65 }
.h { display: flex; align-items: center; gap: 9px } .h svg { color: var(--main) } .h h2 { flex: 1 }
article > p { margin: 6px 0 12px }
.url { display: flex; align-items: center; padding: 2px 4px 2px 11px; border-radius: 8px; background: #f3f5f9 }
.url code { flex: 1; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; font-size: 12.5px }
footer { display: flex; align-items: center; margin-top: 12px }
.sw { display: flex; gap: 12px; padding: 8px 0 } .sw b { color: var(--ink); font-weight: 550 } .mt { margin-top: 14px }
</style>
