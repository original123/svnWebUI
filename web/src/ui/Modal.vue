<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { X } from '@lucide/vue'

const props = defineProps<{ title: string; sub?: string; drawer?: boolean; width?: number; locked?: boolean }>()
const emit = defineEmits<{ close: [] }>()
const el = ref<HTMLDialogElement>()
const before = document.activeElement as HTMLElement | null

onMounted(() => el.value!.showModal())
onBeforeUnmount(() => { el.value?.close(); before?.focus?.() })
const tryClose = () => { if (!props.locked) emit('close') }
let onBack = false
const down = (e: MouseEvent) => { onBack = e.target === el.value }
const up = (e: MouseEvent) => { if (onBack && e.target === el.value) tryClose() }
</script>

<template>
  <dialog ref="el" :class="drawer ? 'drawer' : 'modal'" :style="{ width: (width || (drawer ? 460 : 480)) + 'px' }" :aria-label="title"
    @cancel.prevent="tryClose" @mousedown="down" @click="up">
    <div class="in">
      <header>
        <div><h2>{{ title }}</h2><p v-if="sub" class="sub small">{{ sub }}</p></div>
        <button v-if="!locked" class="btn ghost icon" aria-label="关闭" @click="emit('close')"><X :size="18" /></button>
      </header>
      <div class="body"><slot /></div>
      <footer v-if="$slots.foot"><slot name="foot" /></footer>
    </div>
  </dialog>
</template>

<style scoped>
dialog { max-width: calc(100vw - 32px); background: #fff; box-shadow: var(--sh2) }
.modal { max-height: calc(100vh - 48px); border-radius: 14px }
.drawer { position: fixed; inset: 0 0 0 auto; margin: 0; height: 100vh; max-height: 100vh }
.in { display: flex; flex-direction: column; max-height: inherit }
.drawer .in { height: 100% }
header { display: flex; justify-content: space-between; gap: 12px; padding: 18px 20px 12px 22px }
.body { flex: 1; min-height: 0; overflow: auto; padding: 4px 22px 18px }
footer { display: flex; justify-content: flex-end; gap: 10px; padding: 14px 22px; border-top: 1px solid var(--line) }
</style>
