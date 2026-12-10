<script setup lang="ts">
// 入口。ログインしているかで、出す画面を決める。
// 途中で切れた時は、今の画面（App）を消さずに、上からログインの欄を覆いかぶせる（打ちかけを残す）。
import { nextTick, onMounted, onUnmounted, ref } from 'vue'
import App from './App.vue'
import { ApiError, fetchSession, logout, MESSAGE_FAILED, onSessionExpired, type SessionState, type Staff } from './api'
import LoginPanel from './LoginPanel.vue'
import StaffPicker from './StaffPicker.vue'

const CHECK_EVERY_MS = 60_000

const view = ref<'checking' | 'unreachable' | 'setup' | 'login' | 'app'>('checking')
const expired = ref(false)
const logoutError = ref('')
const app = ref<InstanceType<typeof App> | null>(null)
const picker = ref<InstanceType<typeof StaffPicker> | null>(null)
const receiver = ref<Staff | null>(null)
let returnTo: Element | null = null
// ログインのやり直しより前に聞いた返事は、使わない
let generation = 0

function show(state: SessionState) {
  view.value = state === 'LOGGED_IN' ? 'app' : state === 'SETUP' ? 'setup' : 'login'
}

async function start() {
  view.value = 'checking'
  try {
    show(await fetchSession())
  } catch {
    view.value = 'unreachable'
  }
}

function expire() {
  if (view.value !== 'app' || expired.value) return
  returnTo = document.activeElement
  expired.value = true
}

/** 開いたままでも、切れたことに気づけるように、時々と、画面に戻った時に聞く。 */
async function check() {
  if (view.value !== 'app' || expired.value || document.visibilityState === 'hidden') return
  const asked = generation
  try {
    const state = await fetchSession()
    if (asked === generation && state !== 'LOGGED_IN') expire()
  } catch {
    // つながらないだけなら、画面はそのまま
  }
}

function resume() {
  generation += 1
  expired.value = false
  logoutError.value = ''
  // 切れている間に失敗した一覧を、読み直す
  void app.value?.load()
  void picker.value?.load()
  void nextTick(() => {
    if (returnTo instanceof HTMLElement && returnTo.isConnected) returnTo.focus()
  })
}

function onChanged(state: SessionState) {
  if (!expired.value) show(state)
  else if (state === 'LOGGED_IN') resume()
}

function onDone() {
  if (expired.value) {
    resume()
    return
  }
  generation += 1
  view.value = 'app'
}

async function onLogout() {
  if (!window.confirm('入り直せるのは店長だけです。ログアウトしますか？\n（打ちかけの内容は消えます）')) return
  logoutError.value = ''
  try {
    // 合言葉のクッキーを受け取ってから送る
    await fetchSession()
    await logout()
    generation += 1
    view.value = 'login'
  } catch (e) {
    logoutError.value = `ログアウトできませんでした。${e instanceof ApiError ? e.message : MESSAGE_FAILED}`
  }
}

let timer: ReturnType<typeof setInterval> | undefined

onMounted(() => {
  onSessionExpired(expire)
  timer = setInterval(check, CHECK_EVERY_MS)
  window.addEventListener('focus', check)
  void start()
})

onUnmounted(() => {
  clearInterval(timer)
  window.removeEventListener('focus', check)
  onSessionExpired(() => {})
})
</script>

<template>
  <p
    v-if="view === 'checking'"
    class="gate"
  >
    読み込んでいます…
  </p>

  <div
    v-else-if="view === 'unreachable'"
    class="gate"
  >
    <p
      class="error"
      role="alert"
    >
      つながりません。電話の内容は、紙にメモしてください。
    </p>
    <button
      type="button"
      @click="start"
    >
      もう一度つなぐ
    </button>
  </div>

  <template v-else-if="view === 'app'">
    <div :inert="expired">
      <App
        ref="app"
        :receiver="receiver"
      >
        <template #staff>
          <StaffPicker
            ref="picker"
            @select="receiver = $event"
          />
        </template>
        <template #header>
          <button
            type="button"
            class="logout"
            data-testid="logout"
            @click="onLogout"
          >
            ログアウト
          </button>
        </template>
        <template #banner>
          <p
            v-if="logoutError"
            class="error"
            role="alert"
          >
            {{ logoutError }}
          </p>
        </template>
      </App>
    </div>
    <div
      v-if="expired"
      class="overlay"
    >
      <LoginPanel
        mode="login"
        expired
        @done="onDone"
        @changed="onChanged"
      />
    </div>
  </template>

  <div
    v-else
    class="gate"
  >
    <h1>架空フラワー こもれび<span class="note">（架空の店）</span></h1>
    <LoginPanel
      :mode="view === 'setup' ? 'setup' : 'login'"
      @done="onDone"
      @changed="onChanged"
    />
  </div>
</template>

<style scoped>
.gate { display: grid; justify-items: center; gap: 12px; padding: 32px 12px; }
.gate h1 { margin: 0; font-size: 1.15em; text-align: center; }
/* 目立つが、ほかの色の意味（赤は削除・未払い、緑は登録）と重ならない濃い灰色 */
.logout { background: #4a4a4a; border-color: #4a4a4a; color: #fff; font-weight: bold; }
/* 後ろの内容は見せない（塗りつぶし） */
.overlay { position: fixed; inset: 0; z-index: 100; display: flex; align-items: center; justify-content: center; padding: 12px; overflow: auto; background: var(--bg); }
</style>
