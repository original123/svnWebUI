<script setup lang="ts">
import { levelText, type Level } from '../api'

/** 直接写出权限，不用图标：铅笔容易被当成“编辑”按钮。strong：这里单独设过，加底色；否则是跟随来的，只有文字 */
defineProps<{ level: Level; strong?: boolean; changed?: boolean; mini?: boolean }>()
</script>

<template>
  <span class="lv" :class="[level, { strong, changed, mini }]">{{ levelText(level) }}</span>
</template>

<style scoped>
.lv { display: inline-flex; align-items: center; justify-content: center; min-width: 60px; height: 26px; padding: 0 10px; border: 1px solid transparent; border-radius: 7px; font-size: 13px; white-space: nowrap }
.mini { min-width: 58px; padding: 0 6px }
.rw { color: var(--rw) } .r { color: var(--r) } .no { color: var(--no) }
.strong { font-weight: 600 }
.strong.rw { background: #d3eedf; border-color: #a9d9c0 }
.strong.r { background: #dbe9fb; border-color: #b3cff2 }
.strong.no { background: #fae0dd; border-color: #efbdb7 }
.changed, .strong.changed { border-color: var(--main); box-shadow: 0 0 0 2px #234bd326 }
</style>
