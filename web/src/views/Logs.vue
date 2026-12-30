<script setup lang="ts">
import { ref, watch } from 'vue'
import { Search } from '@lucide/vue'
import { api, run, showName, store } from '../api'

const tab = ref('op'), kw = ref(''), page = ref(1), total = ref(0), loading = ref(false)
const ops = ref<{ time: number; who: string; text: string }[]>([])
const cs = ref<{ rev: string; author: string; date: string; msg: string; count: number; paths: string[] }[]>([])
let seq = 0, timer = 0
const time = (t: number | string) => new Date(t).toLocaleString('zh-CN', { year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit' })
const author = (a: string) => showName(store.users.find((u) => u.name === a)) || a || '未知'
const AC: Record<string, string> = { A: '新增', M: '修改', D: '删除', R: '替换' }
async function load() {
  const n = ++seq
  loading.value = true
  await run(async () => {
    if (tab.value === 'op') {
      const j = await api(`logs?page=${page.value}&q=${encodeURIComponent(kw.value)}`)
      if (n === seq) { ops.value = j.rows; total.value = j.total }
    } else {
      const j = await api(`commits?limit=100&repoId=${tab.value}`)
      if (n === seq) cs.value = j
    }
  })
  if (n === seq) loading.value = false
}
watch(tab, () => { page.value = 1; ops.value = []; cs.value = []; load() })
watch(page, load)
watch(kw, () => { clearTimeout(timer); timer = window.setTimeout(() => (page.value === 1 ? load() : (page.value = 1)), 250) })
load()
</script>

<template>
  <div class="page">
    <div class="head"><div class="t"><h1>记录</h1><p>谁在什么时候改了权限，谁往仓库里提交了什么。</p></div></div>
    <div class="bar">
      <div class="seg"><button :class="{ on: tab === 'op' }" @click="tab = 'op'">管理操作</button><button v-for="r in store.repos.filter((r) => r.exists)" :key="r.id" :class="{ on: tab === r.id }" @click="tab = r.id">{{ r.name }} 提交</button></div>
      <span class="sp" /><div v-if="tab === 'op'" class="search"><Search :size="16" /><input v-model="kw" class="input" type="search" placeholder="搜人名、目录" aria-label="搜人名、目录" /></div>
    </div>
    <div class="card" :class="{ ld: loading }">
      <table v-if="tab === 'op' && ops.length" class="list"><tbody><tr v-for="(o, i) in ops" :key="i"><td class="tm">{{ time(o.time) }}</td><td class="wh">{{ o.who }}</td><td>{{ o.text }}</td></tr></tbody></table>
      <table v-else-if="tab !== 'op' && cs.length" class="list"><tbody>
        <tr v-for="c in cs" :key="c.rev"><td class="tm">{{ time(c.date) }}</td><td class="wh">{{ author(c.author) }}<small v-if="author(c.author) !== c.author" class="sub">{{ c.author }}</small></td><td><div>{{ c.msg || '（没写说明）' }}</div><div v-for="p in c.paths" :key="p" class="sub small">{{ AC[p[0]] || '' }} {{ p.slice(2) }}</div><div v-if="c.count > c.paths.length" class="sub small">共 {{ c.count }} 个文件或目录</div></td><td class="sub mono small">r{{ c.rev }}</td></tr>
      </tbody></table>
      <div v-else class="empty"><h2>{{ loading ? '正在读取…' : '没有记录' }}</h2></div>
    </div>
    <div v-if="tab === 'op' && total > 50" class="pg"><button class="btn sm" :disabled="page === 1" @click="page--">上一页</button><span class="sub">第 {{ page }} 页，共 {{ Math.ceil(total / 50) }} 页</span><button class="btn sm" :disabled="page * 50 >= total" @click="page++">下一页</button></div>
  </div>
</template>

<style scoped>
td { vertical-align: top; overflow-wrap: anywhere } .tm { width: 150px; color: var(--sub); white-space: nowrap } .wh { width: 110px; color: var(--ink); font-weight: 550 } .wh small { display: block; font-weight: 400 } .ld { opacity: .6 }
.pg { display: flex; align-items: center; justify-content: center; gap: 14px; margin-top: 16px }
</style>
