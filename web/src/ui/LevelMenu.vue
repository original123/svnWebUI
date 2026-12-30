<script setup lang="ts">
import { nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import { Check, CornerDownRight } from '@lucide/vue'
import { LEVELS, levelText, type Level } from '../api'

/** 点格子弹出的权限菜单 */
const props = defineProps<{ anchor: HTMLElement; value: Level | null; inherit: { level: Level; from: string } | null; title: string }>()
const emit = defineEmits<{ pick: [Level | null]; close: [] }>()
const el = ref<HTMLElement>()
const pos = ref({ left: '0px', top: '0px' })

function place() {
  const a = props.anchor.getBoundingClientRect(), m = el.value!.getBoundingClientRect()
  const left = Math.min(Math.max(8, a.left + a.width / 2 - m.width / 2), innerWidth - m.width - 8)
  const top = a.bottom + 6 + m.height > innerHeight - 8 ? Math.max(8, a.top - m.height - 6) : a.bottom + 6
  pos.value = { left: left + 'px', top: top + 'px' }
}
function key(e: KeyboardEvent) {
  const bs = [...el.value!.querySelectorAll('button')], i = bs.indexOf(document.activeElement as HTMLButtonElement)
  if (e.key === 'Escape') { e.preventDefault(); e.stopPropagation(); emit('close'); props.anchor.focus() }
  if (e.key === 'ArrowDown' || e.key === 'ArrowUp') { e.preventDefault(); bs[(i + (e.key === 'ArrowDown' ? 1 : bs.length - 1)) % bs.length].focus() }
  if (e.key === 'Tab') emit('close')
}
const out = (e: Event) => { if (!el.value?.contains(e.target as Node) && !props.anchor.contains(e.target as Node)) emit('close') }
const away = (e: Event) => { if (!el.value?.contains(e.target as Node)) emit('close') }
onMounted(async () => {
  place()
  addEventListener('mousedown', out, true)
  addEventListener('scroll', away, true)
  addEventListener('resize', away)
  await nextTick()
  ;(el.value!.querySelector('button.on') as HTMLElement || el.value!.querySelector('button')).focus({ preventScroll: true })
})
onBeforeUnmount(() => {
  removeEventListener('mousedown', out, true)
  removeEventListener('scroll', away, true)
  removeEventListener('resize', away)
})
</script>

<template>
  <div ref="el" class="menu" role="menu" :aria-label="title" :style="pos" @keydown="key">
    <div class="tt">{{ title }}</div>
    <button v-if="inherit" role="menuitemradio" :aria-checked="value === null" :class="{ on: value === null }" @click="emit('pick', null)">
      <CornerDownRight :size="15" class="ic" />
      <span><b>跟随{{ inherit.from }}</b><small>现在是“{{ levelText(inherit.level) }}”</small></span>
      <Check v-if="value === null" :size="15" class="ck" />
    </button>
    <button v-for="l in LEVELS" :key="l.v" role="menuitemradio" :aria-checked="value === l.v" :class="{ on: value === l.v }" @click="emit('pick', l.v)">
      <i :class="l.v" /><span><b>{{ l.t }}</b><small>{{ l.d }}</small></span><Check v-if="value === l.v" :size="15" class="ck" />
    </button>
  </div>
</template>

<style scoped>
.menu { position: fixed; z-index: 50; width: 236px; padding: 6px; border: 1px solid var(--line); border-radius: 12px; background: #fff; box-shadow: var(--sh2) }
.tt { padding: 6px 10px 7px; color: var(--sub); font-size: 12px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap }
button { display: flex; align-items: center; gap: 10px; width: 100%; padding: 7px 10px; border: 0; border-radius: 8px; background: none; text-align: left }
button:hover, button:focus { background: #f1f4f9; outline: none }
button.on { background: var(--main-l) }
span { flex: 1; line-height: 1.35 }
b { display: block; font-weight: 550; color: var(--ink) }
small { color: var(--sub); font-size: 12px }
i { width: 9px; height: 9px; margin: 0 3px; border-radius: 50% }
i.rw { background: var(--rw) } i.r { background: var(--r) } i.no { background: var(--no) }
.ic { color: var(--sub) } .ck { color: var(--main) }
</style>
