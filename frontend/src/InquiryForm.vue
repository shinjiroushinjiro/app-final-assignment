<script setup lang="ts">
import { computed, nextTick, onMounted, reactive, ref } from 'vue'
import {
  ApiError, blankInput, MESSAGE_FAILED, registerInquiry, UncertainError, type Inquiry, type InquiryInput, type Staff,
} from './api'
import InquiryFields from './InquiryFields.vue'
import { suggest, type Contact } from './suggest'

// 左上で選んでいる使う人。保存の前に、切り替え忘れに気づけるように、欄に出す
// history は、過去の名前と電話番号を呼び出すための、今の一覧
const props = defineProps<{ receiver?: Staff | null; history?: Inquiry[] }>()

const emit = defineEmits<{
  saved: [inquiry: Inquiry]
  cancel: []
  uncertain: [] // 返事が来ず、保存されたか分からない（押し直さず、一覧を確かめてもらう）
  abandon: [pending: Promise<unknown>] // 返事を待つ間に閉じた（保存されるかもしれない）
}>()

const CUSTOMER_NAME_MAX = 10 // 裏側の InquiryValidation と同じ

const values = ref<InquiryInput>(reactive(blankInput()))
const saving = ref(false) // 保存の返事を待っている間（もう一度押せなくする）
const message = ref('')
const askDiscard = ref(false)
const form = ref<HTMLFormElement | null>(null)
const fields = ref<InstanceType<typeof InquiryFields> | null>(null)
const keepButton = ref<HTMLButtonElement | null>(null)

let pending: Promise<Inquiry> | null = null // 送って、返事を待っている登録
let lastInput: HTMLElement | null = null // 直前にいた欄（確認を閉じた後に戻る）

// 書きかけ（打ったが、まだ保存していない）
const dirty = computed(() => JSON.stringify(values.value) !== JSON.stringify(blankInput()))

const field = (name: string) => form.value?.querySelector<HTMLElement>(`[name="${name}"]`)
onMounted(() => field('name')?.focus())

const typing = ref<'name' | 'phone'>('name') // 最後に打った欄
const candidates = computed(() => suggest(props.history ?? [], typing.value, { name: values.value.name, phone: values.value.phone }))

// 候補は欄の上に重なるので、お名前か電話番号の欄にいる間だけ出す
const nearContact = ref(false)
const isContact = (element: EventTarget | null) =>
  element instanceof HTMLElement && element.matches('[name="name"], [name="phone"], [data-testid="candidate"]')

function leaveContact(event: FocusEvent) {
  if (!isContact(event.relatedTarget)) nearContact.value = false
}

/** 候補を押したら、名前と電話番号を入れて、次の欄へ。名前の無い記録を選んだ時は、打った名前を残す。 */
function pickContact(contact: Contact) {
  // 前の記録の長い名前（11 文字以上）は、そのままでは登録できないので、打った名前を残す
  if (contact.name && [...contact.name].length <= CUSTOMER_NAME_MAX) values.value.name = contact.name
  values.value.phone = contact.phone
  typing.value = 'phone'
  void nextTick(() => field('requestDetail')?.focus())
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
  // ボタンの上の Enter はそのボタンを押し、メモの Enter は改行する。
  // 受取の時刻のボタンだけは、欄と同じで次へ進む（時刻は矢印キーで選ぶ）
  const target = event.target as HTMLElement
  if (!(target instanceof HTMLInputElement || target instanceof HTMLSelectElement || target.dataset.enter === 'next')) return
  event.preventDefault()
  const stops = [...(form.value?.querySelectorAll<HTMLElement>('input, select, textarea, [data-enter]') ?? [])]
  stops[stops.indexOf(target) + 1]?.focus()
}

/** 登録する。consult が true なら「相談中」にする。 */
async function submit(consult: boolean) {
  if (saving.value) return // 返事を待っている間の、もう一度は無視する
  if (!fields.value?.prepare()) {
    message.value = '受取日が最後まで入っていません'
    return
  }
  saving.value = true
  message.value = ''
  try {
    // 相談かどうかは、送る中身にだけ入れる（欄の値を変えると、失敗した後に書きかけの扱いになる）
    pending = registerInquiry({ ...values.value, consulting: consult, staffId: props.receiver?.id })
    emit('saved', await pending)
  } catch (e) {
    if (e instanceof UncertainError) {
      // 押し直すと二重になるので、閉じて、一覧を確かめてもらう
      emit('uncertain')
      return
    }
    // 入力は残したまま、理由を出す。内部の情報は出さない
    message.value = e instanceof ApiError ? e.message : MESSAGE_FAILED
  } finally {
    pending = null
    saving.value = false
    // 保存中は欄を止めているので、失敗の後は、電話番号の欄にカーソルを置く
    if (message.value && !askDiscard.value) void nextTick(() => field('phone')?.focus())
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
  void nextTick(() => (lastInput ?? field('name'))?.focus())
}

/** 下の一覧から戻る時に呼ぶ。画面の一番上まで戻して、打ちかけの欄にカーソルを戻す。 */
function resume() {
  document.documentElement.scrollTop = 0
  ;(lastInput ?? field('name'))?.focus({ preventScroll: true })
}
defineExpose({ resume })

function rememberInput(event: FocusEvent) {
  nearContact.value = isContact(event.target)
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
    @submit.prevent="submit(false)"
    @keydown="onEnter"
    @focusin="rememberInput"
    @focusout="leaveContact"
  >
    <!-- 編集の欄と取り違えないように、何の欄かを薄い緑の帯で出す -->
    <div class="title">
      <h2>電話の登録（新しい問い合わせ）</h2>
    </div>

    <!-- 欄が長いので、同じボタンを上と下の両方に置く -->
    <div class="top">
      <p
        v-if="receiver !== undefined"
        class="receiver"
        data-testid="receiver"
      >
        受けた人: <strong>{{ receiver ? receiver.name : '記録されません（名前を読み込めません）' }}</strong>
      </p>
      <div class="actions">
        <button
          type="button"
          class="primary"
          :disabled="saving"
          data-testid="submit-top"
          @click="submit(false)"
        >
          {{ saving ? '保存中…' : '登録' }}
        </button>
        <button
          type="button"
          class="consult"
          :disabled="saving"
          data-testid="submit-consult-top"
          @click="submit(true)"
        >
          相談中で登録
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

    <InquiryFields
      ref="fields"
      v-model:values="values"
      :disabled="saving"
      phone-required-only
      @typed="typing = $event"
    >
      <template #candidates>
        <div aria-live="polite">
          <div
            v-if="nearContact && candidates.length"
            class="candidates"
          >
            <span class="note">過去の記録から:</span>
            <button
              v-for="contact in candidates"
              :key="`${contact.name}/${contact.phone}`"
              type="button"
              data-testid="candidate"
              @mousedown.prevent
              @click="pickContact(contact)"
            >
              {{ contact.name || '（名前なし）' }}　{{ contact.phone }}
            </button>
          </div>
        </div>
      </template>
    </InquiryFields>

    <p
      v-if="message"
      class="error"
      role="alert"
      data-testid="form-error"
    >
      {{ message }}
    </p>

    <div class="bottom">
      <div class="actions">
        <button
          type="button"
          class="primary"
          :disabled="saving"
          data-testid="submit"
          @click="submit(false)"
        >
          {{ saving ? '保存中…' : '登録' }}
        </button>
        <button
          type="button"
          class="consult"
          :disabled="saving"
          data-testid="submit-consult"
          @click="submit(true)"
        >
          相談中で登録
        </button>
      </div>
      <!-- 押し間違えないよう、登録のボタンから離して右に置く -->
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
.panel { background: var(--panel); border: 1px solid var(--line); border-radius: 18px; padding: 18px; max-width: 1076px; margin: 0 auto 10px; }
.title { margin: -18px -18px 12px; padding: 10px 18px; border-radius: 17px 17px 0 0; background: var(--head); }
.title h2 { margin: 0; font-size: 1.15em; }
/* 登録の 2 つのボタンは真ん中。「受けた人」は左、「やめる」は右 */
.top, .bottom { display: grid; grid-template-columns: 1fr auto 1fr; align-items: center; gap: 10px; }
.top { margin-bottom: 12px; }
.top > *, .bottom > * { grid-row: 1; }
.receiver { grid-column: 1; margin: 0; }
.top .actions, .bottom .actions { grid-column: 2; }
.candidates { position: absolute; z-index: 6; top: calc(100% + 4px); left: 0; right: 0; display: flex; flex-direction: column; gap: 6px; padding: 10px; background: var(--panel); border: 2px solid var(--main); border-radius: 12px; box-shadow: 0 6px 18px rgb(0 0 0 / 18%); }
.actions { display: flex; flex-wrap: wrap; align-items: center; gap: 12px; }
.bottom { margin-top: 14px; }
.cancel-box { grid-column: 3; justify-self: end; position: relative; }
.cancel, .drop { background: #fbdce8; border-color: #e5a3bd; }
.consult { background: var(--consult); font-weight: bold; }
.discard { position: absolute; z-index: 7; right: -16px; bottom: calc(100% + 10px); width: 26em; max-width: 80vw; display: flex; flex-wrap: wrap; justify-content: flex-end; gap: 8px; padding: 14px; background: var(--panel); border: 2px solid var(--main); border-radius: 14px; box-shadow: 0 8px 22px rgb(0 0 0 / 22%); }
.discard p { flex-basis: 100%; margin: 0; }
</style>
