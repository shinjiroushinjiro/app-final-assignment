<script setup lang="ts">
import { nextTick, onMounted, ref, watch } from 'vue'
import { ApiError, fetchSession, login, MESSAGE_FAILED, setupPassword } from './api'

const props = defineProps<{ mode: 'setup' | 'login'; expired?: boolean }>()
const emit = defineEmits<{ done: []; changed: [state: 'SETUP' | 'LOGGED_OUT' | 'LOGGED_IN'] }>()

const password = ref('')
const confirm = ref('')
const shown = ref(false)
const busy = ref(false)
const message = ref('')
const info = ref('')
const first = ref<HTMLInputElement | null>(null)

const focusFirst = () => void nextTick(() => first.value?.focus())
onMounted(focusFirst)

// 設定とログインが切り替わったら、打った文字を消す
watch(() => props.mode, () => {
  password.value = ''
  confirm.value = ''
  shown.value = false
  message.value = ''
  focusFirst()
})

async function submit() {
  if (busy.value) return
  busy.value = true
  message.value = ''
  info.value = ''
  try {
    // 合言葉のクッキーが消えていることがある（ログアウトの後など）ので、先に受け取る
    const state = await fetchSession()
    const wanted = props.mode === 'setup' ? 'SETUP' : 'LOGGED_OUT'
    if (state !== wanted) {
      emit('changed', state)
      return
    }
    if (props.mode === 'setup') {
      await setupPassword(password.value, confirm.value)
      info.value = '設定しました。もう一度打って、ログインしてください。'
      emit('changed', 'LOGGED_OUT')
    } else {
      await login(password.value)
      password.value = ''
      emit('done')
    }
  } catch (e) {
    message.value = e instanceof ApiError ? e.message : MESSAGE_FAILED
    if (props.mode === 'login') password.value = ''
    focusFirst()
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <form
    class="login"
    @submit.prevent="submit"
  >
    <h2>{{ mode === 'setup' ? '最初の設定' : '店長のログイン' }}</h2>
    <p
      v-if="expired"
      class="info"
    >
      ログインが切れました。打ちかけの内容は残っています。
    </p>
    <p
      v-if="info && mode === 'login'"
      class="info"
      role="status"
    >
      {{ info }}
    </p>
    <label>
      {{ mode === 'setup' ? 'パスワード（12 文字以上）' : 'パスワード' }}
      <input
        ref="first"
        v-model="password"
        name="password"
        :type="shown ? 'text' : 'password'"
        :autocomplete="mode === 'setup' ? 'new-password' : 'current-password'"
        autocapitalize="off"
        spellcheck="false"
      >
    </label>
    <label v-if="mode === 'setup'">
      もう一度
      <input
        v-model="confirm"
        name="confirm"
        :type="shown ? 'text' : 'password'"
        autocomplete="new-password"
        autocapitalize="off"
        spellcheck="false"
      >
    </label>
    <label class="show">
      <input
        v-model="shown"
        type="checkbox"
      >
      打った文字を表示する
    </label>
    <p
      v-if="message"
      class="error"
      role="alert"
    >
      {{ message }}
    </p>
    <button
      type="submit"
      class="primary"
      :disabled="busy"
    >
      {{ busy ? '確認中…' : mode === 'setup' ? '設定する' : 'ログイン' }}
    </button>
  </form>
</template>

<style scoped>
.login { display: grid; gap: 12px; width: 100%; max-width: 380px; margin: 0 auto; padding: 20px; background: var(--panel); border: 1px solid var(--line); border-radius: 18px; }
h2 { margin: 0; font-size: 1.1em; }
label { display: grid; gap: 6px; }
.show { display: flex; align-items: center; gap: 8px; }
.show input { width: auto; min-height: 0; }
.info { margin: 0; padding: 8px 12px; background: var(--hold); border-radius: 12px; font-weight: bold; }
.error { margin: 0; }
</style>
