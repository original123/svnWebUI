<script setup lang="ts">
import { computed, reactive, ref } from 'vue'
import { Check, Copy, Download } from '@lucide/vue'
import { copy, store, type Cred } from '../api'
import Modal from './Modal.vue'

/** 全部复制、下载，或逐个都复制过，才能关掉 */
const whole = ref(false), done = reactive(new Set<string>())
const saved = computed(() => whole.value || store.creds!.list.every((c) => done.has(c.name)))
const page = location.origin
const msg = (c: Cred) => `${c.trueName || c.name}，你的 SVN 账号：\n账号：${c.name}\n密码：${c.pass}\n登录 ${page} 查看你能用的目录和 SVN 地址，也可以在那里改密码。`
async function one(c: Cred) { if (await copy(msg(c), `已复制，可以直接发给 ${c.trueName || c.name}`)) done.add(c.name) }
async function all() { if (await copy(store.creds!.list.map((c) => `${c.trueName}\t${c.name}\t${c.pass}`).join('\n'), '已复制全部，可粘贴到表格')) whole.value = true }
function down() {
  // 防止表格软件把 = + - @ 开头的内容当公式执行
  const q = (s: string) => `"${(/^[=+\-@]/.test(s) ? "'" : '') + s.replace(/"/g, '""')}"`
  const a = document.createElement('a')
  a.href = URL.createObjectURL(new Blob(['\ufeff姓名,账号,密码\n' + store.creds!.list.map((c) => [c.trueName, c.name, c.pass].map(q).join(',')).join('\n')], { type: 'text/csv' }))
  a.download = 'SVN账号密码.csv'
  a.click()
  setTimeout(() => URL.revokeObjectURL(a.href), 1000)
  whole.value = true
}
</script>

<template>
  <Modal :title="store.creds!.title" sub="密码只在这里显示一次，关掉就看不到了。请单独发给本人，不要发到群里。" :width="560" :locked="!saved" @close="store.creds = null">
    <div class="ls">
      <div v-for="c in store.creds!.list" :key="c.name" class="row">
        <div class="who"><b>{{ c.trueName || c.name }}</b><small>{{ c.name }}</small></div>
        <code class="mono">{{ c.pass }}</code>
        <button class="btn sm" @click="one(c)"><component :is="done.has(c.name) ? Check : Copy" :size="14" />{{ done.has(c.name) ? '已复制' : '复制给 TA' }}</button>
      </div>
    </div>
    <template #foot>
      <button class="btn" @click="down"><Download :size="15" />下载表格</button>
      <button class="btn" @click="all"><Copy :size="15" />复制全部</button>
      <button class="btn main" :disabled="!saved" :title="saved ? '' : '请先复制或下载'" @click="store.creds = null">完成</button>
    </template>
  </Modal>
</template>

<style scoped>
.ls { border: 1px solid var(--line); border-radius: 10px; max-height: 50vh; overflow: auto }
.row { display: flex; align-items: center; gap: 14px; padding: 9px 12px; border-bottom: 1px solid var(--line2) }
.row:last-child { border: 0 }
.who { flex: 1; line-height: 1.35 }
.who b { display: block; font-weight: 600; color: var(--ink) }
small { color: var(--sub) }
code { padding: 3px 9px; border-radius: 6px; background: #f1f4f8; color: var(--ink); font-size: 14px; user-select: all }
</style>
