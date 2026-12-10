<script setup lang="ts">
// 書き足し（機能 F-3）。登録の欄とは別の部品にしている（登録は、素早さを優先した 2 欄だけ）。
import { computed, nextTick, onMounted, reactive, ref } from 'vue'
import {
  ApiError, fetchInquiries, GoneError, MESSAGE_FAILED, StaleError, UncertainError, updateInquiry,
  type Inquiry, type InquiryInput,
} from './api'
import TimePicker from './TimePicker.vue'
import { missingFields, todayInJapan, toHalfWidth } from './text'

const props = defineProps<{ item: Inquiry }>()
const emit = defineEmits<{
  saved: [inquiry: Inquiry]
  refreshed: [inquiry: Inquiry] // 読み直した最新の内容（一覧の行も直す）
  closed: []
  abandon: [pending: Promise<unknown>] // 返事を待つ間に閉じた（保存されるかもしれない）
}>()

const LABELS: Record<keyof InquiryInput, string> = {
  name: 'お名前', phone: '電話番号', requestDetail: '用件', budget: '予算', pickupDate: '受取日', pickupTime: '受取の時刻',
}
const KEYS = Object.keys(LABELS) as (keyof InquiryInput)[]

function valuesOf(item: Inquiry): InquiryInput {
  return {
    name: item.customerName ?? '',
    phone: item.phone,
    requestDetail: item.requestDetail ?? '',
    budget: item.budget ?? '',
    pickupDate: item.pickupDate ?? '',
    pickupTime: item.pickupTime ?? '',
  }
}

let initial = valuesOf(props.item) // 開いた時（読み直した時）の内容
let version = props.item.version
const values = reactive<InquiryInput>({ ...initial })

const saving = ref(false)
const reloading = ref(false)
const message = ref('')
const changed = ref<string[]>([]) // 読み直して分かった、自分の入力と食い違う欄
const needReload = ref(false)
const gone = ref(false)
const askDiscard = ref(false)
const form = ref<HTMLFormElement | null>(null)
const keepButton = ref<HTMLButtonElement | null>(null)
const dateInput = ref<HTMLInputElement | null>(null)

let pending: Promise<Inquiry> | null = null
let lastInput: HTMLInputElement | null = null
let afterClose: (() => void) | null = null // 閉じた後にすること（別の欄を開くなど）

const dirty = computed(() => KEYS.some((key) => values[key] !== initial[key]))
const missing = computed(() => missingFields(values))
const past = computed(() => values.pickupDate !== '' && values.pickupDate < todayInJapan())

const inputs = () => [...(form.value?.querySelectorAll<HTMLInputElement>('input') ?? [])]

/** 開いたら、次に埋める欄にカーソルを置く。全部あれば、お名前。 */
onMounted(() => {
  const empty = inputs().find((input) => input.value === '')
  ;(empty ?? inputs()[0])?.focus()
})

function fixPhone() {
  values.phone = toHalfWidth(values.phone)
}

/** Enter で次の欄に移る。Esc は、やめる（確認が出ていれば「続ける」に戻る）。 */
function onKey(event: KeyboardEvent) {
  if (event.isComposing || event.keyCode === 229) return
  if (event.key === 'Escape') {
    event.preventDefault()
    if (askDiscard.value) keepEditing()
    else cancel()
    return
  }
  if (event.key !== 'Enter' || !(event.target instanceof HTMLInputElement)) return
  event.preventDefault()
  const all = inputs()
  all[all.indexOf(event.target) + 1]?.focus()
}

async function submit() {
  if (saving.value || reloading.value || gone.value) return
  fixPhone()
  // 日付が打ちかけだと、値は空になる。そのまま送ると、前の日付が黙って消える
  if (dateInput.value?.validity.badInput) {
    message.value = '受取日が最後まで入っていません'
    dateInput.value.focus()
    return
  }
  saving.value = true
  message.value = ''
  changed.value = []
  try {
    pending = updateInquiry(props.item.id, version, { ...values })
    emit('saved', await pending)
  } catch (e) {
    // 入力は残したまま、理由を出す
    if (e instanceof UncertainError) {
      message.value = '保存できたか分かりません。「最新の内容を読み込む」で確かめてください。念のため紙にもメモしてください。'
      needReload.value = true
    } else {
      message.value = e instanceof ApiError ? e.message : MESSAGE_FAILED
      needReload.value = e instanceof StaleError
      gone.value = e instanceof GoneError
    }
  } finally {
    pending = null
    saving.value = false
    // 保存中は欄を止めているので、失敗の後は、元の欄にカーソルを戻す
    if (message.value && !askDiscard.value) void nextTick(() => lastInput?.focus())
  }
}

/** 最新の内容を読む。自分が直した欄は残し、直していない欄は最新にする。 */
async function reload() {
  if (reloading.value) return
  reloading.value = true
  message.value = ''
  try {
    const latest = (await fetchInquiries()).find((i) => i.id === props.item.id)
    if (!latest) {
      gone.value = true
      needReload.value = false
      message.value = 'この記録は削除されています'
      return
    }
    const now = valuesOf(latest)
    const conflicts: string[] = []
    for (const key of KEYS) {
      if (values[key] === initial[key]) values[key] = now[key]
      else if (now[key] !== initial[key] && now[key] !== values[key]) conflicts.push(`${LABELS[key]}（保存されていた内容: ${now[key] || '空'}）`)
    }
    initial = now
    version = latest.version
    changed.value = conflicts
    needReload.value = false
    message.value = dirty.value
      ? '最新の内容を読み込みました。確かめて、もう一度「保存」を押してください'
      : '最新の内容を読み込みました。打った内容は、保存されていました'
    emit('refreshed', latest)
  } catch (e) {
    message.value = e instanceof ApiError ? e.message : MESSAGE_FAILED
  } finally {
    reloading.value = false
  }
}

function close() {
  const next = afterClose
  if (pending) {
    // 次の欄を開くと知らせが消えるので、先に開いてから、知らせを出してもらう
    const sent = pending
    next?.()
    emit('abandon', sent)
  } else {
    emit('closed')
    next?.()
  }
}

function keepEditing() {
  askDiscard.value = false
  afterClose = null
  void nextTick(() => (lastInput ?? inputs()[0])?.focus())
}

function rememberInput(event: FocusEvent) {
  if (event.target instanceof HTMLInputElement) lastInput = event.target
}

function cancel() {
  if (!dirty.value) {
    close()
    return
  }
  askDiscard.value = true
  void nextTick(() => keepButton.value?.focus())
}

/** ほかの欄を開く前に閉じる。書きかけがあれば、先に確かめる。 */
function requestClose(next: () => void) {
  afterClose = next
  cancel()
}
defineExpose({ requestClose })
</script>

<template>
  <form
    ref="form"
    class="panel"
    aria-label="編集・書き足し"
    novalidate
    autocomplete="off"
    @submit.prevent="submit"
    @keydown="onKey"
    @focusin="rememberInput"
  >
    <p
      class="need"
      data-testid="need"
    >
      {{ missing.length ? `受付中にするには: ${missing.join('・')}` : '保存すると「受付中」になります' }}
    </p>
    <!-- 保存中は打てないようにする（返事が来ると欄が閉じ、その間に打った文字が消えるため） -->
    <fieldset
      class="grid"
      :disabled="saving"
    >
      <label>
        <span>お名前</span>
        <input
          v-model="values.name"
          name="name"
          maxlength="40"
        >
      </label>
      <label>
        <span>電話番号（必ず）</span>
        <input
          v-model="values.phone"
          name="phone"
          maxlength="20"
          inputmode="tel"
          @change="fixPhone"
        >
      </label>
      <label>
        <span>用件（花束・アレンジなど）</span>
        <input
          v-model="values.requestDetail"
          name="requestDetail"
          maxlength="100"
        >
      </label>
      <label>
        <span>予算（税込）</span>
        <input
          v-model="values.budget"
          name="budget"
          maxlength="20"
        >
      </label>
      <label>
        <span>受取日</span>
        <input
          ref="dateInput"
          v-model="values.pickupDate"
          name="pickupDate"
          type="date"
        >
        <span
          v-if="past"
          class="warn"
          data-testid="past"
        >受取日が過ぎています（保存はできます）</span>
      </label>
      <TimePicker v-model="values.pickupTime" />
    </fieldset>

    <p
      v-if="message"
      class="error"
      role="alert"
      data-testid="form-error"
    >
      {{ message }}
    </p>
    <ul
      v-if="changed.length"
      data-testid="conflicts"
    >
      <li
        v-for="line in changed"
        :key="line"
      >
        {{ line }}
      </li>
    </ul>
    <button
      v-if="needReload"
      type="button"
      data-testid="reload"
      :disabled="reloading"
      @click="reload"
    >
      {{ reloading ? '読み込み中…' : '最新の内容を読み込む' }}
    </button>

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
        :disabled="saving || reloading || gone"
        data-testid="submit"
      >
        {{ saving ? '保存中…' : '保存' }}
      </button>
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
.need { margin: 0 0 10px; font-weight: bold; }
.grid { display: grid; grid-template-columns: repeat(3, 1fr); gap: 10px 14px; border: 0; margin: 0; padding: 0; min-width: 0; }
label > span:first-child { display: block; margin-bottom: 4px; font-size: 0.85em; color: var(--sub); }
.warn { display: block; margin-top: 4px; font-size: 0.85em; font-weight: bold; color: var(--unpaid-text); }
.actions { display: flex; align-items: center; gap: 8px; margin-top: 14px; }
.actions .cancel { margin-left: auto; }
.discard { margin-top: 12px; padding: 10px 14px; border: 1px solid var(--button-line); border-radius: 12px; background: var(--soft); display: flex; flex-wrap: wrap; gap: 8px; align-items: center; }
.discard p { flex-basis: 100%; margin: 0; }
.grid > * { min-width: 0; }
@media (max-width: 700px) { .grid { grid-template-columns: 1fr; } }
</style>
