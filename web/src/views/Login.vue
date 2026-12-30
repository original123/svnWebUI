<script setup lang="ts">
import { reactive, ref } from 'vue'
import { ClipboardList } from '@lucide/vue'
import { api } from '../api'

const props = defineProps<{ setup: boolean; file: string }>()
const emit = defineEmits<{ done: [] }>()
const f = reactive({ token: '', name: '', trueName: '', pass: '', again: '' })
const err = ref(''), busy = ref(false)
async function go() {
  err.value = ''
  if (props.setup && f.pass !== f.again) { err.value = '两次输入的密码不一样'; return }
  busy.value = true
  try {
    await api(props.setup ? 'setup' : 'login', f)
    emit('done')
  } catch (e) {
    err.value = (e as Error).message
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <div class="wrap">
    <form class="card" @submit.prevent="go">
      <div class="logo"><ClipboardList :size="22" /></div>
      <h1>{{ setup ? '创建管理员' : 'SVN 管理' }}</h1>
      <p class="sub">{{ setup ? '第一次使用，先建一个管理员账号' : '用你的 SVN 账号登录' }}</p>
      <template v-if="setup">
        <label class="field"><span>初始化口令</span><input v-model.trim="f.token" class="input mono" required autocomplete="off" /><small>在服务器上查看：{{ file }}</small></label>
        <label class="field"><span>姓名</span><input v-model.trim="f.trueName" class="input" autocomplete="name" /></label>
      </template>
      <label class="field"><span>账号</span><input v-model.trim="f.name" class="input" required autocomplete="username" autocapitalize="off" spellcheck="false" :autofocus="!setup" /></label>
      <label class="field"><span>密码</span><input v-model="f.pass" class="input" type="password" required :autocomplete="setup ? 'new-password' : 'current-password'" /><small v-if="setup">至少 10 位，不能包含账号名</small></label>
      <label v-if="setup" class="field"><span>再输一次密码</span><input v-model="f.again" class="input" type="password" required autocomplete="new-password" /></label>
      <p class="err" role="alert">{{ err }}</p>
      <button class="btn main" :disabled="busy">{{ busy ? '请稍等…' : setup ? '创建并进入' : '登录' }}</button>
      <p v-if="!setup" class="sub small tip">忘记密码请找管理员重设</p>
    </form>
  </div>
</template>

<style scoped>
.wrap { display: grid; place-items: center; min-height: 100%; padding: 24px }
form { width: 372px; max-width: 100%; padding: 32px 32px 26px; border-radius: 16px; box-shadow: 0 10px 40px #16202e14 }
.logo { display: grid; place-items: center; width: 44px; height: 44px; margin-bottom: 16px; border-radius: 12px; background: var(--main); color: #fff }
h1 + p { margin: 2px 0 22px }
.err { min-height: 22px; margin: -4px 0 8px; color: var(--no) }
.btn { width: 100%; height: 40px }
.tip { margin-top: 14px; text-align: center }
</style>
