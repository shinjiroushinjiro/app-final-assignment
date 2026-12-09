<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ApiError, MESSAGE_FAILED, registerInquiry, type Inquiry } from './api'
import { toHalfWidth } from './text'

const emit = defineEmits<{
  saved: [inquiry: Inquiry]
  cancel: []
}>()

const name = ref('')
const phone = ref('')
const saving = ref(false) // 保存の返事を待っている間（もう一度押せなくする）
const message = ref('')
const askDiscard = ref(false)
const nameInput = ref<HTMLInputElement | null>(null)
const phoneInput = ref<HTMLInputElement | null>(null)

// 書きかけ（打ったが、まだ保存していない）
const dirty = computed(() => name.value !== '' || phone.value !== '')

onMounted(() => nameInput.value?.focus())

/** 電話番号は、全角で打っても、半角に直す。 */
function fixPhone() {
  phone.value = toHalfWidth(phone.value)
}

/**
 * Enter で次の欄に移る（漢字の変換を確定する Enter では動かない）。ボタンは Enter の移動先にしない。
 * 欄の中の Enter で、意図せず登録されないように、送信はボタンを押した時だけにする。
 */
function onEnter(event: KeyboardEvent) {
  // keyCode 229 は、変換中の Enter（Safari など、isComposing が間に合わない場合の備え）
  if (event.key !== 'Enter' || event.isComposing || event.keyCode === 229) return
  if (!(event.target instanceof HTMLInputElement)) return // ボタンの上の Enter は、そのボタンを押す
  event.preventDefault()
  if (event.target === nameInput.value) phoneInput.value?.focus()
}

async function submit() {
  if (saving.value) return // 返事を待っている間の、もう一度は無視する
  fixPhone()
  saving.value = true
  message.value = ''
  try {
    emit('saved', await registerInquiry({ name: name.value, phone: phone.value }))
  } catch (e) {
    // 入力は残したまま、理由を出す。内部の情報は出さない
    message.value = e instanceof ApiError ? e.message : MESSAGE_FAILED
    phoneInput.value?.focus()
  } finally {
    saving.value = false
  }
}

/** やめる。書きかけがあれば、消す前に確かめる。 */
function cancel() {
  if (dirty.value) askDiscard.value = true
  else emit('cancel')
}
</script>

<template>
  <form
    class="panel"
    novalidate
    autocomplete="off"
    @submit.prevent="submit"
    @keydown="onEnter"
  >
    <div class="grid">
      <label>
        <span>お名前（なくてもよい）</span>
        <input
          ref="nameInput"
          v-model="name"
          name="name"
          maxlength="40"
        >
      </label>
      <label>
        <span>電話番号（必ず）</span>
        <input
          ref="phoneInput"
          v-model="phone"
          name="phone"
          maxlength="20"
          inputmode="tel"
          @change="fixPhone"
        >
      </label>
    </div>

    <p
      v-if="message"
      class="error"
      role="alert"
      data-testid="form-error"
    >
      {{ message }}
    </p>

    <div
      v-if="askDiscard"
      class="discard"
      role="alertdialog"
      aria-label="書きかけの確認"
    >
      <p>書きかけがあります。やめると、打った内容は消えます。</p>
      <button
        type="button"
        data-testid="keep"
        @click="askDiscard = false"
      >
        続ける
      </button>
      <button
        type="button"
        data-testid="drop"
        @click="emit('cancel')"
      >
        書きかけを消してやめる
      </button>
    </div>

    <div class="actions">
      <button
        type="submit"
        class="primary"
        :disabled="saving"
        data-testid="submit"
      >
        {{ saving ? '保存中…' : '登録' }}
      </button>
      <!-- 押し間違えないよう、登録のボタンから離して右に置く -->
      <button
        type="button"
        class="cancel"
        data-testid="cancel"
        @click="cancel"
      >
        やめる
      </button>
    </div>
  </form>
</template>

<style scoped>
.panel { background: var(--panel); border: 1px solid var(--line); border-radius: 18px; padding: 18px; margin: 10px 0; }
.grid { display: grid; grid-template-columns: repeat(2, 1fr); gap: 10px 14px; }
label > span { display: block; margin-bottom: 4px; font-size: 0.85em; color: var(--sub); }
.actions { display: flex; align-items: center; gap: 8px; margin-top: 14px; }
.actions .cancel { margin-left: auto; }
.discard { margin-top: 12px; padding: 10px 14px; border: 1px solid var(--button-line); border-radius: 12px; background: var(--soft); display: flex; flex-wrap: wrap; gap: 8px; align-items: center; }
.discard p { flex-basis: 100%; margin: 0; }
</style>
