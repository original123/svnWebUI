<script setup lang="ts">
import { reactive, ref } from 'vue'
import { Copy, FolderOpen } from '@lucide/vue'
import { api, copy, run, store, type Level } from '../api'
import LevelBadge from '../ui/Level.vue'

const projects = ref<{ name: string; url: string; owner: boolean; level: Level }[]>([])
const repos = ref<{ id: string; name: string; mark?: string; url: string; level: Level; readOnly: boolean; dirs: { path: string; level: Level }[] }[] | null>(null)
run(async () => { const j = await api('me'); projects.value = j.projects; repos.value = j.repos })
const f = reactive({ old: '', pass: '', again: '' }), err = ref(''), busy = ref(false)
const enc = (u: string, p: string) => u + p.split('/').map(encodeURIComponent).join('/')
async function save() {
  err.value = f.pass !== f.again ? '两次输入的新密码不一样' : ''
  if (err.value) return
  busy.value = true
  if (await run(() => api('me/password', { old: f.old, pass: f.pass }), '密码已修改，SVN 客户端下次会要求重新输入')) { Object.assign(f, { old: '', pass: '', again: '' }); store.me!.weak = false }
  busy.value = false
}
</script>

<template>
  <div class="page nr">
    <div class="head"><div class="t"><h1>我的 SVN</h1><p>复制地址，在 SVN 客户端里“检出”（Checkout）就能用。</p></div></div>
    <div v-if="repos && !repos.length" class="card empty"><h2>还没有给你开权限</h2><p>请联系管理员。</p></div>
    <article v-if="projects.length" class="card">
      <div class="h"><h2>我的项目</h2><span class="sub small">只检出自己的项目，又快又省空间</span></div>
      <div v-for="p in projects" :key="p.url" class="d pj"><FolderOpen :size="16" /><span><b>{{ p.name.slice(p.name.lastIndexOf('/') + 1) }}</b><small>{{ p.name.slice(0, p.name.lastIndexOf('/')) }}</small></span><span v-if="p.owner" class="tag blue">负责人</span><LevelBadge :level="p.level" strong /><button class="btn sm" @click="copy(p.url, '地址已复制')"><Copy :size="14" />复制地址</button></div>
    </article>
    <article v-for="r in repos" :key="r.id" class="card">
      <div class="h"><h2>{{ r.name }}</h2><LevelBadge v-if="r.level !== 'no'" :level="r.level" strong /><span v-if="r.readOnly" class="tag warn">只读仓库</span><span class="sp" /><button v-if="r.level !== 'no'" class="btn sm" @click="copy(r.url, '地址已复制')"><Copy :size="14" />复制地址</button></div>
      <p v-if="r.mark" class="sub">{{ r.mark }}</p>
      <p v-if="r.level !== 'no'" class="mono small sub">{{ r.url }}</p>
      <template v-if="r.dirs.length">
        <p class="small lb">{{ r.level === 'no' ? '你只能访问下面这些目录，要用各自的地址检出：' : '这些目录的权限和上面不同：' }}</p>
        <div v-for="d in r.dirs" :key="d.path" class="d"><FolderOpen :size="15" /><span>{{ d.path.slice(1) }}</span><LevelBadge :level="d.level" strong /><button class="btn ghost icon" :aria-label="'复制 ' + d.path + ' 的地址'" title="复制地址" @click="copy(enc(r.url, d.path), '地址已复制')"><Copy :size="14" /></button></div>
      </template>
      <p v-if="r.level !== 'no'" class="tip small">不用拉整个仓库：在“版本库浏览器”里找到自己的项目，只检出那一个文件夹就行。</p>
    </article>
    <form class="card" @submit.prevent="save">
      <h2>修改密码</h2><p class="sub mb">SVN 和这个页面用同一个密码。</p>
      <input class="hid" type="text" autocomplete="username" :value="store.me?.name" readonly tabindex="-1" aria-hidden="true" />
      <label class="field"><span>原密码</span><input v-model="f.old" class="input" type="password" required autocomplete="current-password" /></label>
      <label class="field"><span>新密码</span><input v-model="f.pass" class="input" type="password" required minlength="10" autocomplete="new-password" /><small>至少 10 位，不能包含账号名</small></label>
      <label class="field"><span>再输一次新密码</span><input v-model="f.again" class="input" type="password" required autocomplete="new-password" /></label>
      <p class="err" role="alert">{{ err }}</p>
      <button class="btn main" :disabled="busy">修改密码</button>
    </form>
  </div>
</template>

<style scoped>
.nr { max-width: 760px }
article, form { padding: 18px 20px; margin-bottom: 14px }
.h { display: flex; align-items: center; gap: 10px } .lb { margin: 12px 0 4px } .mb { margin-bottom: 16px }
.d { display: flex; align-items: center; gap: 8px; padding: 4px 0; border-bottom: 1px solid var(--line2) } .d svg { color: #7c93b8 } .d > span:nth-child(2) { flex: 1 }
.pj { padding: 8px 0 } .pj:last-child { border: 0; padding-bottom: 0 } .pj span { line-height: 1.35 } .pj b { display: block; color: var(--ink); font-weight: 550 } .pj small { color: var(--sub); font-size: 12px }
.tip { margin-top: 12px; padding: 9px 12px; border-radius: 8px; background: var(--main-l); color: var(--main-d) }
form .input { max-width: 340px } .err { color: var(--no) } .err:not(:empty) { margin-bottom: 10px }
.hid { position: absolute; width: 1px; height: 1px; opacity: 0; pointer-events: none }
</style>
