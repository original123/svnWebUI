<script setup lang="ts">
import { computed } from 'vue'
import { hue, showName } from '../api'

const props = defineProps<{ user: { name: string; trueName: string }; size?: number }>()
const text = computed(() => {
  const n = showName(props.user)
  return /[\u4e00-\u9fa5]/.test(n) ? n.slice(-2) : n.slice(0, 2).toUpperCase()
})
const h = computed(() => hue(props.user.name))
const s = computed(() => props.size || 32)
</script>

<template>
  <span class="av" aria-hidden="true" :style="{ width: s + 'px', height: s + 'px', fontSize: s * .36 + 'px', background: `hsl(${h} 52% 92%)`, color: `hsl(${h} 48% 32%)` }">{{ text }}</span>
</template>

<style scoped>
.av { display: inline-flex; flex: none; align-items: center; justify-content: center; border-radius: 50%; font-weight: 600 }
</style>
