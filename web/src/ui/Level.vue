<script setup lang="ts">
import { Eye, EyeOff, Pencil } from '@lucide/vue'
import { levelText, type Level } from '../api'

/** strong：这里单独设过；否则是跟随来的，淡显。mini：用在矩阵里，跟随来的只显示图标 */
defineProps<{ level: Level; strong?: boolean; changed?: boolean; mini?: boolean }>()
</script>

<template>
  <span class="lv" :class="[level, { strong, changed, mini }]">
    <Pencil v-if="level === 'rw'" :size="12.5" /><Eye v-else-if="level === 'r'" :size="13.5" /><EyeOff v-else :size="13.5" /><template v-if="strong || !mini">{{ levelText(level) }}</template>
  </span>
</template>

<style scoped>
.lv { display: inline-flex; align-items: center; justify-content: center; gap: 4px; min-width: 68px; height: 26px; padding: 0 8px; border: 1px solid transparent; border-radius: 7px; font-size: 13px; color: #8693a6; white-space: nowrap }
.lv.r:not(.strong) { color: #6d95c9 } .lv.no:not(.strong) { color: #c78f89 }
.mini { min-width: 62px; padding: 0 5px; gap: 3px; font-size: 12.5px }
.mini:not(.strong) { color: #b4bfcd } .mini.r:not(.strong) { color: #86a9d8 } .mini.no:not(.strong) { color: #d79c95 }
.strong { font-weight: 550 }
.strong.rw { background: var(--rw-l); color: var(--rw) }
.strong.r { background: var(--r-l); color: var(--r) }
.strong.no { background: var(--no-l); color: var(--no) }
.changed { border-color: var(--main); box-shadow: 0 0 0 2px #234bd326 }
</style>
