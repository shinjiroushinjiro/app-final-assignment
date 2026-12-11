<script setup lang="ts">
// 書き足し（機能 F-3）。入力欄の並びは、登録と同じ部品（InquiryFields.vue）。
import { computed, nextTick, onMounted, reactive, ref, shallowRef, watch } from 'vue'
import {
  ApiError, fetchInquiries, GoneError, MESSAGE_FAILED, StaleError, UncertainError, updateInquiry,
  type Inquiry, type InquiryInput, type InquiryStatus,
} from './api'
import InquiryFields from './InquiryFields.vue'
import { STATUS_LABELS } from './order'
import { formatReceived, METHOD_LABELS, missingFields, WAY_LABELS } from './text'

const props = defineProps<{ item: Inquiry }>()
const emit = defineEmits<{
  saved: [inquiry: Inquiry]
  refreshed: [inquiry: Inquiry] // 読み直した最新の内容（一覧の行も直す）
  closed: []
  abandon: [pending: Promise<unknown>] // 返事を待つ間に閉じた（保存されるかもしれない）
}>()

// 見出しの帯の色（一覧の状態の色と同じ）
const STATUS_COLOR: Record<InquiryStatus, string> = {
  ON_HOLD: 'var(--hold)', CONSULTING: 'var(--consult)', ACCEPTED: 'var(--accept)', UNPAID: 'var(--unpaid)', DONE: 'var(--done)',
}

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

// 開いた時（読み直した時）の内容。入れ替えた時に、書きかけの判定（dirty）もやり直すように ref にする
const initial = shallowRef(valuesOf(props.item))
let version = props.item.version
const values = reactive<InquiryInput>({ ...initial.value })
const model = ref<InquiryInput>(values) // 欄の部品に渡す（中身は values と同じ入れ物）
const fields = ref<InstanceType<typeof InquiryFields> | null>(null)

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

let pending: Promise<Inquiry> | null = null
let lastInput: HTMLElement | null = null
let afterClose: (() => void) | null = null // 閉じた後にすること（別の欄を開くなど）

const dirty = computed(() => KEYS.some((key) => values[key] !== initial.value[key]))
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
  const lead = status.value === 'CONSULTING' ? '相談中のままにするには「相談中のまま保存」を押してください。' : ''
  if (values.callRequested) return `${lead}「保存」を押すと「保留」になります（こちらから電話するため）`
  return lead + (missing.value.length
    ? `受付中にするには、次の欄を入力してください: ${missing.value.join('・')}`
    : '「保存」を押すと「受付中」になります')
})
// 渡し終えた記録と、取りやめた記録は、相談中に戻さない
const canConsult = computed(() => !cancelled.value && status.value !== 'DONE' && status.value !== 'UNPAID')
const consultingNow = computed(() => canConsult.value && status.value === 'CONSULTING')

// Enter で移る先（欄と、受取の時刻・閉じているメモのボタン）
const inputs = () =>
  [...(form.value?.querySelectorAll<HTMLElement>('input, select, textarea, [data-enter]') ?? [])]
    .filter((e) => !e.matches(':disabled'))

// 「足りない項目」の名前から、その欄を探す
const FIELD_OF: Record<string, string> = {
  お名前: '[name="name"]', 用件: '[name="requestDetail"]', 予算: '[name="budget"]', 受取日: '[name="pickupDate"]',
  受取の時刻: '[data-testid="slot"]', 受け取り方: '[name="receiveWay"]', 都道府県: '[name="prefecture"]',
  市区町村と番地: '[name="city"]', 支払い方法: '[name="paymentMethod"]',
}

// 案内に出ている欄は、枠を黄色にする（渡し終えた・取りやめた記録と、電話する約束がある時は、案内に出ないので付けない）
const lacking = computed(() => {
  if (cancelled.value || status.value === 'DONE' || status.value === 'UNPAID' || values.callRequested) return []
  return missing.value
})

function markLacking() {
  form.value?.querySelectorAll('.lack').forEach((e) => e.classList.remove('lack'))
  for (const name of lacking.value) {
    // 受取の時刻は、選ぶボタンと「時刻指定」の両方に付ける
    const selector = name === '受取の時刻' ? '[data-testid="slot"], [data-testid="exact"]' : FIELD_OF[name]
    if (selector) form.value?.querySelectorAll(selector).forEach((e) => e.classList.add('lack'))
  }
}
// 配達を選ぶと欄が増えるので、画面を描いた後に付ける
watch(() => [lacking.value.join(), values.receiveWay], markLacking, { flush: 'post' })
onMounted(markLacking)
// 時刻指定と選び方を行き来すると、ボタンが作り直されて印が消える。押した後に付け直す
const markAgain = () => { void nextTick(markLacking) }

/** 開いたら、次に埋める欄にカーソルを置く。全部あれば、お名前。 */
onMounted(() => {
  const first = missing.value[0]
  const target = first ? form.value?.querySelector<HTMLElement>(FIELD_OF[first] ?? '') : null
  ;(target ?? inputs()[0])?.focus()
})

/** Enter で次の欄に移る。Esc は、やめる（確認が出ていれば「続ける」に戻る）。 */
function onKey(event: KeyboardEvent) {
  if (event.isComposing || event.keyCode === 229) return
  if (event.key === 'Escape') {
    event.preventDefault()
    if (askDiscard.value) keepEditing()
    else cancel()
    return
  }
  const target = event.target as HTMLElement
  if (event.key !== 'Enter') return
  if (!(target instanceof HTMLInputElement || target instanceof HTMLSelectElement || target.dataset.enter === 'next')) return
  event.preventDefault()
  const all = inputs()
  all[all.indexOf(target) + 1]?.focus()
}

/** 保存する。consult が true なら「相談中」にする。 */
async function submit(consult: boolean) {
  if (saving.value || reloading.value || gone.value) return
  if (!fields.value?.prepare()) {
    message.value = '受取日が最後まで入っていません'
    return
  }
  saving.value = true
  message.value = ''
  changed.value = []
  try {
    // 受けた日時は、直した時だけ送る（送らなければ、秒まで元のまま）
    const receivedAt = values.receivedAt === initial.value.receivedAt ?undefined : values.receivedAt
    // 相談かどうかは、送る中身にだけ入れる（欄の値を変えると、失敗した後に書きかけの扱いになる）
    pending = updateInquiry(props.item.id, version, { ...values, consulting: consult, receivedAt })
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
  // 保存の返事を待つ間は読まない（版の番号と内容の入れ替えが重ならないように）
  if (saving.value || reloading.value) return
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
      if (values[key] === initial.value[key]) assign(key, now)
      else if (now[key] !== initial.value[key] &&now[key] !== values[key]) conflicts.push(`${LABELS[key]}（保存されていた内容: ${shown(key, now[key])}）`)
    }
    initial.value = now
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
    aria-label="編集"
    novalidate
    autocomplete="off"
    @submit.prevent
    @keydown="onKey"
    @click="markAgain"
    @keyup="markAgain"
    @focusin="rememberInput"
  >
    <!-- 登録の欄と取り違えないように、「編集中」と、だれの記録かを、状態の色の帯で出す -->
    <div
      class="title"
      :style="{ background: STATUS_COLOR[status] }"
    >
      <h2>
        編集中: {{ item.customerName || '（名前なし）' }}　{{ item.phone }}
        <span class="state">{{ STATUS_LABELS[status] }}</span>
      </h2>
    </div>

    <!-- 欄が長いので、同じボタンを上と下の両方に置く -->
    <div class="top">
      <p
        class="need"
        data-testid="need"
      >
        ※ {{ needText }}
      </p>
      <div class="actions">
        <button
          type="button"
          :class="{ primary: !consultingNow }"
          :disabled="saving || reloading || gone"
          data-testid="submit-top"
          @click="submit(false)"
        >
          {{ saving ? '保存中…' : '保存' }}
        </button>
        <button
          v-if="canConsult"
          type="button"
          class="consult"
          :class="{ now: consultingNow }"
          :disabled="saving || reloading || gone"
          data-testid="submit-consult-top"
          @click="submit(true)"
        >
          {{ consultingNow ? '相談中のまま保存' : '相談中で保存' }}
        </button>
      </div>
    </div>
    <!-- 上のボタンを押して断られた時に、下まで見なくても分かるように（読み上げは、下の 1 つだけ） -->
    <p
      v-if="message"
      class="error"
      aria-hidden="true"
      data-testid="form-error-top"
    >
      {{ message }}
    </p>
    <!-- 下のボタンは欄が長くて画面の外になるので、知らせのすぐ下にも置く -->
    <button
      v-if="needReload"
      type="button"
      class="reload-top"
      data-testid="reload-top"
      :disabled="saving || reloading"
      @click="reload"
    >
      {{ reloading ? '読み込み中…' : '最新の内容を読み込む' }}
    </button>

    <InquiryFields
      ref="fields"
      v-model:values="model"
      :disabled="saving"
    >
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
          <!-- めったに直さないので、文字と同じくらいの小さいボタン -->
          <button
            type="button"
            class="small"
            data-testid="fix-received"
            @click="fixReceived"
          >
            編集
          </button>
        </p>
      </div>
    </InquiryFields>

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
      :disabled="saving || reloading"
      @click="reload"
    >
      {{ reloading ? '読み込み中…' : '最新の内容を読み込む' }}
    </button>

    <div class="bottom">
      <div class="actions">
        <button
          type="button"
          :class="{ primary: !consultingNow }"
          :disabled="saving || reloading || gone"
          data-testid="submit"
          @click="submit(false)"
        >
          {{ saving ? '保存中…' : '保存' }}
        </button>
        <button
          v-if="canConsult"
          type="button"
          class="consult"
          :class="{ now: consultingNow }"
          :disabled="saving || reloading || gone"
          data-testid="submit-consult"
          @click="submit(true)"
        >
          {{ consultingNow ? '相談中のまま保存' : '相談中で保存' }}
        </button>
      </div>
      <div class="cancel-box">
        <!-- 確認は、押した「やめる」のすぐ上にカードで出す（目を動かさずに読める） -->
        <div
          v-if="askDiscard"
          class="discard"
          role="alertdialog"
          aria-label="書きかけの確認"
        >
          <p>書きかけがあります。やめると、打った内容は消えます。</p>
          <button
            type="button"
            class="drop"
            data-testid="drop"
            @click="close"
          >
            書きかけを消してやめる
          </button>
          <!-- 「続ける」は「やめる」の真上（同じ所を続けて押しても、消えない） -->
          <button
            ref="keepButton"
            type="button"
            data-testid="keep"
            @click="keepEditing"
          >
            続ける
          </button>
        </div>
        <button
          type="button"
          class="cancel"
          data-testid="cancel"
          @click="cancel"
        >
          やめる
        </button>
      </div>
    </div>
  </form>
</template>

<style scoped>
.panel { background: var(--panel); border: 1px solid var(--line); border-radius: 18px; padding: 18px; max-width: 1076px; margin: 0 auto; }
.title { margin: -18px -18px 12px; padding: 10px 18px; border-radius: 17px 17px 0 0; }
.title h2 { margin: 0; font-size: 1.15em; overflow-wrap: anywhere; }
.state { margin-left: 8px; padding: 1px 10px; border: 1px solid var(--sub); border-radius: 6px; font-size: 0.85em; white-space: nowrap; }
/* 保存のボタンは真ん中。案内の文は上の行、「やめる」は右 */
.top { display: flex; flex-direction: column; align-items: center; gap: 8px; margin-bottom: 12px; }
/* 足りない欄は、薄い黄色の地と枠（欄の部品の中なので :deep） */
/* 2 つ目は、時刻指定で出る入力欄（隣のボタンに印が残っている） */
.panel :deep(.lack:not([data-cancel])), .panel :deep(input[type="time"]:has(+ .lack)) { background: #fff8dc; border: 2px solid #e9c64d; }
/* 案内は、欄の見出し（メモなど）と同じ小さい字 */
.need { align-self: stretch; margin: 0; font-size: 0.85em; color: var(--sub); }
.bottom { display: grid; grid-template-columns: 1fr auto 1fr; align-items: center; gap: 10px; }
.bottom > * { grid-row: 1; }
.bottom .actions { grid-column: 2; }
.reload-top { display: block; margin: 0 0 12px; }
.wide { grid-column: 1 / -1; }
.wide label > span { display: block; margin-bottom: 4px; font-size: 0.85em; color: var(--sub); }
.received { display: flex; align-items: center; gap: 10px; margin: 0; font-size: 0.85em; color: var(--sub); }
.received .small { min-height: 0; padding: 0 10px; font-size: 1em; line-height: 1.6; }
.actions { display: flex; flex-wrap: wrap; align-items: center; gap: 12px; }
.bottom { margin-top: 14px; }
.cancel-box { grid-column: 3; justify-self: end; position: relative; }
.cancel, .drop { background: #fbdce8; border-color: #e5a3bd; }
.consult { background: var(--consult); font-weight: bold; }
.consult.now { border: 3px solid var(--main); }
.discard { position: absolute; z-index: 7; right: -16px; bottom: calc(100% + 10px); width: 26em; max-width: 80vw; display: flex; flex-wrap: wrap; justify-content: flex-end; gap: 8px; padding: 14px; background: var(--panel); border: 2px solid var(--main); border-radius: 14px; box-shadow: 0 8px 22px rgb(0 0 0 / 22%); }
.discard p { flex-basis: 100%; margin: 0; }
</style>
