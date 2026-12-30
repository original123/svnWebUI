<script setup lang="ts">
import { inject, reactive } from 'vue'
import { ChevronRight, Folder } from '@lucide/vue'
import { api, levelText, toast, type User } from '../api'
import LevelBadge from '../ui/Level.vue'
import type { Kind } from './perm'

const props = defineProps<{ repoId: string; t: Kind; id: string; user?: User; path: string; names: string[]; depth?: number }>()
const p = inject<any>('perm')
const opened = reactive<Record<string, string[] | null>>({})
const full = (n: string) => (props.path === '/' ? '' : props.path) + '/' + n
async function toggle(n: string) {
  if (n in opened) { delete opened[n]; return }
  opened[n] = null
  try {
    opened[n] = await api<string[]>(`dirs?repoId=${props.repoId}&path=${encodeURIComponent(full(n))}`)
  } catch (e) {
    delete opened[n]
    toast((e as Error).message, true)
  }
}
</script>

<template>
  <ul>
    <li v-if="!depth" class="row top"><span class="n"><b>整个仓库</b></span><button class="cell" @click="p.open($event, t, id, '/', user)"><LevelBadge :level="p.eff(t, id, '/', user)" :strong="!!p.own(t, id, '/')" :changed="p.isChanged(t, id, '/')" /></button></li>
    <li v-for="n in names" :key="n">
      <div class="row" :style="{ paddingLeft: (depth || 0) * 18 + 'px' }">
        <button class="n" :aria-expanded="n in opened" @click="toggle(n)"><ChevronRight :size="15" :class="{ dn: n in opened }" /><Folder :size="15" class="fd" /><span>{{ n }}</span></button>
        <button class="cell" :aria-label="`${n} ${levelText(p.eff(t, id, full(n), user))}`" @click="p.open($event, t, id, full(n), user)"><LevelBadge :level="p.eff(t, id, full(n), user)" :strong="!!p.own(t, id, full(n))" :changed="p.isChanged(t, id, full(n))" /></button>
      </div>
      <template v-if="n in opened">
        <p v-if="opened[n] === null" class="e" :style="{ paddingLeft: ((depth || 0) + 1) * 18 + 22 + 'px' }">正在读取…</p>
        <p v-else-if="!opened[n]!.length" class="e" :style="{ paddingLeft: ((depth || 0) + 1) * 18 + 22 + 'px' }">没有下级目录</p>
        <DirTree v-else :repo-id="repoId" :t="t" :id="id" :user="user" :path="full(n)" :names="opened[n]!" :depth="(depth || 0) + 1" />
      </template>
    </li>
  </ul>
</template>

<style scoped>
ul { margin: 0; padding: 0; list-style: none }
.row { display: flex; align-items: center; gap: 8px; border-bottom: 1px solid var(--line2) }
.row:hover { background: #f8fafd }
.top { padding: 2px 0 2px 6px }
.n { display: flex; flex: 1; align-items: center; gap: 6px; min-width: 0; padding: 7px 2px; border: 0; background: none; text-align: left }
.n span { overflow: hidden; text-overflow: ellipsis; white-space: nowrap }
.n svg { flex: none; color: var(--faint); transition: transform .12s }
.dn { transform: rotate(90deg) }
.n .fd { color: #7c93b8 }
.cell { flex: none; padding: 3px; border: 0; border-radius: 9px; background: none }
.cell:hover { background: #e4eaf4 }
.e { padding: 6px 0; color: var(--faint); font-size: 13px }
</style>
