<script setup lang="ts">
import { onBeforeUnmount, reactive, ref } from 'vue'
import { DatabaseBackup, RotateCw } from '@lucide/vue'
import { api, loadRepos, run } from '../api'
import Modal from '../ui/Modal.vue'

const s = ref<{ running: boolean; port: string; host: string; url: string; protocol: string; backup: { on: boolean; dir: string; running: boolean; time: string | null; ok: string | null; error: string | null } } | null>(null)
const f = reactive({ port: '', host: '' }), busy = ref(false), ask = ref(false)
const set = (j: any) => { s.value = j; f.port = j.port; f.host = j.host }
const load = () => run(async () => set(await api('service')))
load()
const when = (t: string) => new Date(Number(t)).toLocaleString('zh-CN', { month: 'numeric', day: 'numeric', hour: '2-digit', minute: '2-digit' })
let timer = 0
onBeforeUnmount(() => clearTimeout(timer))
/** 备份在后台跑，每 2 秒看一次有没有完成 */
async function poll() {
  const j = await api('service').catch(() => null)
  if (j && s.value) s.value.backup = j.backup
  if (!j || j.backup.running) timer = window.setTimeout(poll, 2000)
}
async function backup() { if (await run(() => api('service/backup', {}))) { s.value!.backup.running = true; timer = window.setTimeout(poll, 800) } }
async function save(restart: boolean) {
  ask.value = false
  busy.value = true
  if (await run(async () => set(await api('service/save', { port: String(f.port), host: f.host, restart })), '已保存')) await run(loadRepos)
  else await load()
  busy.value = false
}
</script>

<template>
  <div class="page nr">
    <div class="head"><div class="t"><h1>服务设置</h1><p>大家连接 SVN 用的地址和端口。</p></div></div>
    <div v-if="s" class="card bx">
      <div class="st"><i :class="{ on: s.running }" /><div><b>{{ s.running ? 'SVN 服务正在运行' : 'SVN 服务没有运行' }}</b><p class="mono small sub">{{ s.url }}</p></div><span class="sp" /><button class="btn" :disabled="busy" @click="s.running ? (ask = true) : save(true)"><RotateCw :size="15" />{{ s.running ? '重启' : '启动' }}</button></div>
      <form @submit.prevent="String(f.port) !== s.port ? (ask = true) : save(false)">
        <label class="field"><span>对外地址</span><input v-model.trim="f.host" class="input mono" placeholder="留空则用当前网页的地址" /><small>IP 或域名，用来生成给大家复制的 SVN 地址</small></label>
        <label class="field"><span>端口</span><input v-model="f.port" class="input mono" inputmode="numeric" required pattern="\d{2,5}" /><small>用 Docker 部署时，要和映射到外面的端口一样，一般不用改</small></label>
        <button class="btn main" :disabled="busy || (String(f.port) === s.port && f.host === s.host)">保存</button>
      </form>
    </div>
    <div v-if="s" class="card bx bk">
      <DatabaseBackup :size="20" />
      <div v-if="!s.backup.on"><b>没有开启自动备份</b><p class="sub small">启动时加上参数 --backup.dir=备份目录，最好放在另一块盘上。</p></div>
      <div v-else><b>{{ s.backup.running ? '正在备份…' : '每天 2:30 自动备份' }}</b>
        <p v-if="s.backup.error" class="bad small">{{ when(s.backup.time!) }} 备份失败：{{ s.backup.error }}</p>
        <p class="sub small">{{ s.backup.ok ? `最近一次成功：${when(s.backup.ok)}` : '还没有成功备份过' }}，存放在 <span class="mono">{{ s.backup.dir }}</span></p></div>
      <span class="sp" /><button v-if="s.backup.on" class="btn" :disabled="s.backup.running" @click="backup">立即备份</button>
    </div>
    <p class="sub small ab">基于开源项目 <a href="https://github.com/cym1102/svnWebUI" target="_blank" rel="noreferrer">svnWebUI</a> 改造，木兰宽松许可证</p>
    <Modal v-if="ask" title="重启 SVN 服务？" :width="400" @close="ask = false"><p>正在上传或下载的人会中断，需要重试。{{ s && String(f.port) !== s.port ? '改端口后，大家本地的 SVN 地址也要跟着改。' : '' }}</p><template #foot><button class="btn" @click="ask = false">取消</button><button class="btn main" @click="save(true)">重启</button></template></Modal>
  </div>
</template>

<style scoped>
.nr { max-width: 720px } .bx { padding: 20px 22px }
.bk { display: flex; align-items: center; gap: 14px; margin-top: 14px } .bk svg { flex: none; color: var(--main) } .bk b { color: var(--ink); font-weight: 600 } .bk .mono { overflow-wrap: anywhere } .bk .btn svg { color: inherit } .bad { color: var(--no) } .ab { margin-top: 16px }
.st { display: flex; align-items: center; gap: 12px; padding-bottom: 18px; margin-bottom: 18px; border-bottom: 1px solid var(--line) } .st b { color: var(--ink); font-weight: 600 }
i { width: 10px; height: 10px; border-radius: 50%; background: var(--no) } i.on { background: #22a565; box-shadow: 0 0 0 4px #22a56526 }
</style>
