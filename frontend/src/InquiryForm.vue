<script setup lang="ts">
import { computed, nextTick, onMounted, ref } from 'vue'
import { ApiError, MESSAGE_FAILED, registerInquiry, UncertainError, type Inquiry, type Staff } from './api'
import FollowUpFields from './FollowUpFields.vue'
import MemoField from './MemoField.vue'
import { suggest, type Contact } from './suggest'
import { toHalfWidth } from './text'

// 左上で選んでいる使う人。保存の前に、切り替え忘れに気づけるように、欄に出す
// history は、過去の名前と電話番号を呼び出すための、今の一覧
const props = defineProps<{ receiver?: Staff | null; history?: Inquiry[] }>()

const emit = defineEmits<{
  saved: [inquiry: Inquiry]
  cancel: []
  uncertain: [] // 返事が来ず、保存されたか分からない（押し直さず、一覧を確かめてもらう）
  abandon: [pending: Promise<unknown>] // 返事を待つ間に閉じた（保存されるかもしれない）
}>()

const name = ref('')
const phone = ref('')
const consulting = ref(false)
const callRequested = ref(false)
const callMemo = ref('')
const memo = ref('')
const saving = ref(false) // 保存の返事を待っている間（もう一度押せなくする）
const message = ref('')
const askDiscard = ref(false)
const nameInput = ref<HTMLInputElement | null>(null)
const phoneInput = ref<HTMLInputElement | null>(null)
const keepButton = ref<HTMLButtonElement | null>(null)

let pending: Promise<Inquiry> | null = null // 送って、返事を待っている登録
let lastInput: HTMLElement | null = null // 直前にいた欄（確認を閉じた後に戻る）

// 書きかけ（打ったが、まだ保存していない）
const dirty = computed(() =>
  name.value !== '' || phone.value !== '' || consulting.value || callRequested.value || callMemo.value !== '' || memo.value !== '')

onMounted(() => nameInput.value?.focus())

const typing = ref<'name' | 'phone'>('name') // 最後に打った欄
const candidates = computed(() => suggest(props.history ?? [], typing.value, { name: name.value, phone: phone.value }))
const form = ref<HTMLFormElement | null>(null)

/** 候補を押したら、名前と電話番号を入れて、次の欄へ。名前の無い記録を選んだ時は、打った名前を残す。 */
function pickContact(contact: Contact) {
  if (contact.name) name.value = contact.name
  phone.value = contact.phone
  typing.value = 'phone'
  void nextTick(() => form.value?.querySelector<HTMLElement>('[name="consulting"]')?.focus())
}

/** 電話番号は、全角で打っても、半角に直す。 */
function fixPhone() {
  phone.value = toHalfWidth(phone.value)
}

/**
 * Enter で次の欄に移る（漢字の変換を確定する Enter では動かない）。ボタンは Enter の移動先にしない。
 * 欄の中の Enter で、意図せず登録されないように、送信はボタンを押した時だけにする。
 */
function onEnter(event: KeyboardEvent) {
  // 漢字の変換中の Esc・Enter は、変換のためのもの（keyCode 229 は、isComposing が間に合わない場合の備え）
  if (event.isComposing || event.keyCode === 229) return
  // Esc: 確認が出ていれば「続ける」に戻り、無ければ、やめる（書きかけがあれば確認が出る）
  if (event.key === 'Escape') {
    event.preventDefault()
    if (askDiscard.value) keepEditing()
    else cancel()
    return
  }
  if (event.key !== 'Enter') return
  // ボタンの上の Enter はそのボタンを押し、メモの Enter は改行する
  if (!(event.target instanceof HTMLInputElement || event.target instanceof HTMLSelectElement)) return
  event.preventDefault()
  const form = event.currentTarget as HTMLFormElement
  const fields = [...form.querySelectorAll<HTMLElement>('input, select, textarea')]
  fields[fields.indexOf(event.target) + 1]?.focus()
}

async function submit() {
  if (saving.value) return // 返事を待っている間の、もう一度は無視する
  fixPhone()
  saving.value = true
  message.value = ''
  try {
    pending = registerInquiry({
      name: name.value,
      phone: phone.value,
      staffId: props.receiver?.id,
      consulting: consulting.value,
      callRequested: callRequested.value,
      callMemo: callMemo.value,
      memo: memo.value,
    })
    emit('saved', await pending)
  } catch (e) {
    if (e instanceof UncertainError) {
      // 押し直すと二重になるので、閉じて、一覧を確かめてもらう
      emit('uncertain')
      return
    }
    // 入力は残したまま、理由を出す。内部の情報は出さない
    message.value = e instanceof ApiError ? e.message : MESSAGE_FAILED
    phoneInput.value?.focus()
  } finally {
    pending = null
    saving.value = false
  }
}

/** 入力欄を閉じる。返事を待っている間なら、「やめた」とは言えない（保存されるかもしれない）。 */
function close() {
  if (pending) emit('abandon', pending)
  else emit('cancel')
}

/** 書きかけの確認を閉じて、直前にいた欄へ戻る。 */
function keepEditing() {
  askDiscard.value = false
  void nextTick(() => (lastInput ?? nameInput.value)?.focus())
}

function rememberInput(event: FocusEvent) {
  if (!(event.target instanceof HTMLButtonElement)) lastInput = event.target as HTMLElement
}

/** やめる。書きかけがあれば、消す前に確かめる。 */
function cancel() {
  if (!dirty.value) {
    close()
    return
  }
  askDiscard.value = true
  // キーボードで続けられるよう、「続ける」にカーソルを移す（間違って消さない側）
  void nextTick(() => keepButton.value?.focus())
}
</script>

<template>
  <form
    ref="form"
    class="panel"
    novalidate
    autocomplete="off"
    @submit.prevent="submit"
    @keydown="onEnter"
    @focusin="rememberInput"
  >
    <p
      v-if="receiver !== undefined"
      class="receiver"
      data-testid="receiver"
    >
      受けた人: <strong>{{ receiver ? receiver.name : '記録されません（名前を読み込めません）' }}</strong>
    </p>
    <div class="grid">
      <label>
        <span>お名前（なくてもよい）</span>
        <input
          ref="nameInput"
          v-model="name"
          name="name"
          maxlength="40"
          @input="typing = 'name'"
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
          @input="typing = 'phone'"
          @change="fixPhone"
        >
      </label>
      <!-- 候補が出ても下の欄が動かないように、場所を取っておく -->
      <div
        class="candidates"
        aria-live="polite"
      >
        <template v-if="candidates.length">
          <span class="note">過去の記録から:</span>
          <button
            v-for="contact in candidates"
            :key="`${contact.name}/${contact.phone}`"
            type="button"
            data-testid="candidate"
            @click="pickContact(contact)"
          >
            {{ contact.name || '（名前なし）' }}　{{ contact.phone }}
          </button>
        </template>
      </div>
      <FollowUpFields
        v-model:consulting="consulting"
        v-model:call-requested="callRequested"
        v-model:call-memo="callMemo"
      />
      <MemoField v-model="memo" />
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
        ref="keepButton"
        type="button"
        data-testid="keep"
        @click="keepEditing"
      >
        続ける
      </button>
      <button
        type="button"
        data-testid="drop"
        @click="close"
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
.receiver { margin: 0 0 10px; }
.grid { display: grid; grid-template-columns: repeat(2, 1fr); gap: 10px 14px; }
label > span { display: block; margin-bottom: 4px; font-size: 0.85em; color: var(--sub); }
.candidates { grid-column: 1 / -1; display: flex; flex-wrap: wrap; align-items: center; gap: 8px; min-height: 42px; }
.actions { display: flex; align-items: center; gap: 8px; margin-top: 14px; }
.actions .cancel { margin-left: auto; }
.discard { margin-top: 12px; padding: 10px 14px; border: 1px solid var(--button-line); border-radius: 12px; background: var(--soft); display: flex; flex-wrap: wrap; gap: 8px; align-items: center; }
.discard p { flex-basis: 100%; margin: 0; }
</style>
