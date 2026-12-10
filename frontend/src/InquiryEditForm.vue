<script setup lang="ts">
// 書き足し（機能 F-3）。登録の欄とは別の部品にしている（登録は、素早さを優先した 2 欄だけ）。
import { computed, nextTick, onMounted, reactive, ref } from 'vue'
import {
  ApiError, fetchInquiries, GoneError, MESSAGE_FAILED, StaleError, UncertainError, updateInquiry,
  type Inquiry, type InquiryInput,
} from './api'
import CardField from './CardField.vue'
import FollowUpFields from './FollowUpFields.vue'
import MemoField from './MemoField.vue'
import TimePicker from './TimePicker.vue'
import { formatReceived, METHOD_LABELS, missingFields, todayInJapan, toHalfWidth, WAY_LABELS } from './text'

const props = defineProps<{ item: Inquiry }>()
const emit = defineEmits<{
  saved: [inquiry: Inquiry]
  refreshed: [inquiry: Inquiry] // 読み直した最新の内容（一覧の行も直す）
  closed: []
  abandon: [pending: Promise<unknown>] // 返事を待つ間に閉じた（保存されるかもしれない）
}>()

const LABELS: Record<keyof InquiryInput, string> = {
  name: 'お名前', phone: '電話番号', requestDetail: '用件', budget: '予算', pickupDate: '受取日', pickupTime: '受取の時刻',
  receiveWay: '受け取り方', postalCode: '郵便番号', prefecture: '都道府県', city: '市区町村と番地', building: '建物名',
  paymentMethod: '支払い方法', paid: '支払い', cardMessage: 'メッセージカード',
  consulting: '相談', callRequested: 'こちらから電話', callMemo: '電話のメモ', memo: 'メモ', receivedAt: '受けた日時',
}
const KEYS = Object.keys(LABELS) as (keyof InquiryInput)[]

/** 保存されていた値を、画面の言葉にする。 */
function shown(key: keyof InquiryInput, value: string | boolean = ''): string {
  if (key === 'paid') return value ? '済み' : 'まだ'
  if (key === 'cardMessage') return String(value) || 'カードなし'
  if (key === 'consulting') return value ? 'する' : 'しない'
  if (key === 'callRequested') return value ? '電話する' : '電話しない'
  if (key === 'receivedAt') return formatReceived(String(value))
  if (key === 'receiveWay') return WAY_LABELS[String(value)] ?? '空'
  if (key === 'paymentMethod') return METHOD_LABELS[String(value)] ?? '空'
  return String(value) || '空'
}

function valuesOf(item: Inquiry): InquiryInput {
  return {
    name: item.customerName ?? '',
    phone: item.phone,
    requestDetail: item.requestDetail ?? '',
    budget: item.budget ?? '',
    pickupDate: item.pickupDate ?? '',
    pickupTime: item.pickupTime ?? '',
    receiveWay: item.receiveWay ?? '',
    postalCode: item.postalCode ?? '',
    prefecture: item.prefecture ?? '',
    city: item.city ?? '',
    building: item.building ?? '',
    paymentMethod: item.paymentMethod ?? '',
    paid: item.paid ?? false,
    cardMessage: item.cardMessage ?? '',
    consulting: item.consulting ?? false,
    callRequested: item.callRequested ?? false,
    callMemo: item.callMemo ?? '',
    memo: item.memo ?? '',
    receivedAt: item.receivedAt.slice(0, 16),
  }
}

/** 値を 1 つ入れ替える（欄ごとに型が違うため、ここでまとめる）。 */
function assign<K extends keyof InquiryInput>(key: K, from: InquiryInput) {
  values[key] = from[key]
}

let initial = valuesOf(props.item) // 開いた時（読み直した時）の内容
let version = props.item.version
const values = reactive<InquiryInput>({ ...initial })

const saving = ref(false)
const fixingReceived = ref(false) // 受けた日時の「直す」を押した
const receivedInput = ref<HTMLInputElement | null>(null)

function fixReceived() {
  fixingReceived.value = true
  void nextTick(() => receivedInput.value?.focus())
}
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
let lastInput: HTMLElement | null = null
let afterClose: (() => void) | null = null // 閉じた後にすること（別の欄を開くなど）

const dirty = computed(() => KEYS.some((key) => values[key] !== initial[key]))
const missing = computed(() => missingFields(values))
const status = ref(props.item.status)
const cancelled = ref(props.item.cancelled)

/** 保存すると、どの状態になるかの案内（裏側の InquiryChange.statusAfterSave と同じ決まり）。 */
const needText = computed(() => {
  if (cancelled.value) return '保存しても「完了」（取りやめ）のままです'
  if (status.value === 'DONE' || status.value === 'UNPAID') {
    if (!values.paid) return status.value === 'DONE' ? '保存すると「未払い」になります' : '保存しても「未払い」のままです'
    if (status.value === 'DONE') return '保存しても「完了」のままです'
  }
  if (values.callRequested) return '保存すると「保留」になります（こちらから電話するため）'
  if (values.consulting) return '保存すると「相談中」になります'
  return missing.value.length ? `受付中にするには: ${missing.value.join('・')}` : '保存すると「受付中」になります'
})
const past = computed(() => values.pickupDate !== '' && values.pickupDate < todayInJapan())

const inputs = () =>
  [...(form.value?.querySelectorAll<HTMLElement>('input, select, textarea') ?? [])].filter((e) => !e.matches(':disabled'))

// 「足りない項目」の名前から、その欄を探す
const FIELD_OF: Record<string, string> = {
  お名前: '[name="name"]', 用件: '[name="requestDetail"]', 予算: '[name="budget"]', 受取日: '[name="pickupDate"]',
  受取の時刻: '[data-testid="slot"]', 受け取り方: '[name="receiveWay"]', 都道府県: '[name="prefecture"]',
  市区町村と番地: '[name="city"]', 支払い方法: '[name="paymentMethod"]',
}

/** 開いたら、次に埋める欄にカーソルを置く。全部あれば、お名前。 */
onMounted(() => {
  const first = missing.value[0]
  const target = first ? form.value?.querySelector<HTMLElement>(FIELD_OF[first] ?? '') : null
  ;(target ?? inputs()[0])?.focus()
})

// 来店に変えると、打った（保存してあった）お届け先は残らないので、先に知らせる
const addressDropped = computed(() =>
  values.receiveWay !== 'DELIVERY' && [values.postalCode, values.prefecture, values.city, values.building].some((v) => v !== ''))

function fixPhone() {
  values.phone = toHalfWidth(values.phone)
}

function fixPostal() {
  values.postalCode = toHalfWidth(values.postalCode)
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
  const target = event.target
  if (event.key !== 'Enter' || !(target instanceof HTMLInputElement || target instanceof HTMLSelectElement)) return
  event.preventDefault()
  const all = inputs()
  all[all.indexOf(target) + 1]?.focus()
}

async function submit() {
  if (saving.value || reloading.value || gone.value) return
  fixPhone()
  fixPostal()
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
    // 受けた日時は、直した時だけ送る（送らなければ、秒まで元のまま）
    const receivedAt = values.receivedAt === initial.receivedAt ? undefined : values.receivedAt
    pending = updateInquiry(props.item.id, version, { ...values, receivedAt })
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
      if (values[key] === initial[key]) assign(key, now)
      else if (now[key] !== initial[key] && now[key] !== values[key]) conflicts.push(`${LABELS[key]}（保存されていた内容: ${shown(key, now[key])}）`)
    }
    initial = now
    version = latest.version
    status.value = latest.status
    cancelled.value = latest.cancelled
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
  if (!(event.target instanceof HTMLButtonElement)) lastInput = event.target as HTMLElement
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
      {{ needText }}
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
      <label>
        <span>受け取り方</span>
        <select
          v-model="values.receiveWay"
          name="receiveWay"
        >
          <option value="">未記入</option>
          <option
            v-for="(text, code) in WAY_LABELS"
            :key="code"
            :value="code"
          >{{ text }}</option>
        </select>
      </label>

      <!-- 配達の時だけ。ひとまとまりと分かるように、線で囲む -->
      <div
        v-if="values.receiveWay === 'DELIVERY'"
        class="address"
        data-testid="address"
      >
        <span class="caption">お届け先</span>
        <label>
          <span>郵便番号（なくてもよい）</span>
          <input
            v-model="values.postalCode"
            name="postalCode"
            maxlength="8"
            inputmode="numeric"
            @change="fixPostal"
          >
        </label>
        <label>
          <span>都道府県</span>
          <input
            v-model="values.prefecture"
            name="prefecture"
            maxlength="10"
          >
        </label>
        <label>
          <span>市区町村と番地</span>
          <input
            v-model="values.city"
            name="city"
            maxlength="100"
          >
        </label>
        <label>
          <span>建物名（なくてもよい）</span>
          <input
            v-model="values.building"
            name="building"
            maxlength="100"
          >
        </label>
      </div>
      <p
        v-if="addressDropped"
        class="warn wide"
        data-testid="address-dropped"
      >
        「配達」でない時は、打ったお届け先は保存されません
      </p>

      <label>
        <span>支払い方法</span>
        <select
          v-model="values.paymentMethod"
          name="paymentMethod"
        >
          <option value="">未記入</option>
          <option
            v-for="(text, code) in METHOD_LABELS"
            :key="code"
            :value="code"
          >{{ text }}</option>
        </select>
      </label>
      <label>
        <span>支払い</span>
        <select
          v-model="values.paid"
          name="paid"
        >
          <option :value="false">まだ</option>
          <option :value="true">済み</option>
        </select>
      </label>
      <CardField v-model="values.cardMessage" />
      <FollowUpFields
        v-model:consulting="values.consulting"
        v-model:call-requested="values.callRequested"
        v-model:call-memo="values.callMemo"
      />
      <MemoField v-model="values.memo" />
      <!-- 間違って書き換えないように、ふだんは文字で見せて、「直す」を押した時だけ欄にする -->
      <div class="wide">
        <label v-if="fixingReceived">
          <span>受けた日時</span>
          <input
            ref="receivedInput"
            v-model="values.receivedAt"
            name="receivedAt"
            type="datetime-local"
          >
        </label>
        <p
          v-else
          class="received"
        >
          受けた日時: {{ formatReceived(values.receivedAt ?? '') }}
          <button
            type="button"
            data-testid="fix-received"
            @click="fixReceived"
          >
            直す
          </button>
        </p>
      </div>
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
.received { display: flex; align-items: center; gap: 10px; margin: 0; }
.grid { display: grid; grid-template-columns: repeat(3, 1fr); gap: 10px 14px; border: 0; margin: 0; padding: 0; min-width: 0; }
label > span:first-child { display: block; margin-bottom: 4px; font-size: 0.85em; color: var(--sub); }
.warn { display: block; margin-top: 4px; font-size: 0.85em; font-weight: bold; color: var(--unpaid-text); }
.actions { display: flex; align-items: center; gap: 8px; margin-top: 14px; }
.actions .cancel { margin-left: auto; }
.discard { margin-top: 12px; padding: 10px 14px; border: 1px solid var(--button-line); border-radius: 12px; background: var(--soft); display: flex; flex-wrap: wrap; gap: 8px; align-items: center; }
.discard p { flex-basis: 100%; margin: 0; }
.grid > * { min-width: 0; }
.wide, .address { grid-column: 1 / -1; }
.address { display: grid; grid-template-columns: repeat(2, 1fr); gap: 10px 14px; padding: 12px 14px 14px; border: 1px solid var(--button-line); border-radius: 14px; background: var(--soft); }
.address .caption { grid-column: 1 / -1; font-weight: bold; }
@media (max-width: 700px) { .address { grid-template-columns: 1fr; } }
@media (max-width: 700px) { .grid { grid-template-columns: 1fr; } }
</style>
