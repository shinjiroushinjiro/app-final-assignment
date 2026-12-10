<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import {
  ApiError, changeStatus, deleteInquiry,fetchInquiries, GoneError, MESSAGE_FAILED, MESSAGE_UNCERTAIN, StaleError, UncertainError,
  type Inquiry, type Staff, type StatusAction,
} from './api'
import InquiryEditForm from './InquiryEditForm.vue'
import InquiryForm from './InquiryForm.vue'
import InquiryList from './InquiryList.vue'
import { inTab, STATUS_LABELS, type Tab } from './order'

// 左上で選んでいる使う人（入口が渡す）。null は、名前を読み込めていない
defineProps<{ receiver?: Staff | null }>()

const items = ref<Inquiry[]>([])
const loading = ref(true)
const listError = ref('')
const formOpen = ref(false)
const notice = ref('') // 保存できたか分からない時などの知らせ
const moved = ref('') // 保存した行が、今の一覧に出ない時の知らせ
const tab = ref<Tab>('ALL')
watch(tab, () => { moved.value = '' }) // タブを切り替えたら、役目が終わる

/** 保存した行が、今の一覧に出ない時は、どこにあるかを知らせる（タブは変えない）。 */
function tellWhere(inquiry: Inquiry, message: (label: string) => string) {
  notice.value = ''
  moved.value = inTab(inquiry.status, tab.value) ? '' : message(STATUS_LABELS[inquiry.status])
}
const openButton = ref<HTMLButtonElement | null>(null)

/** 入力欄を閉じて、カーソルを「＋ 登録」に戻す（キーボードで続けて操作できる）。 */
function closeForm() {
  formOpen.value = false
  void nextTick(() => openButton.value?.focus())
}

const entryForm = ref<InstanceType<typeof InquiryForm> | null>(null)

const editing = ref<Inquiry | null>(null)
const editForm = ref<InstanceType<typeof InquiryEditForm> | null>(null)
const list = ref<InstanceType<typeof InquiryList> | null>(null)

function showForm() {
  notice.value = ''
  moved.value = ''
  formOpen.value = true
}

/** 編集の途中でも、電話が来たら登録できる。書きかけがあれば、先に確かめる。 */
function openForm() {
  if (editForm.value) editForm.value.requestClose(showForm)
  else showForm()
}

function startEdit(inquiry: Inquiry) {
  const show = () => {
    notice.value = ''
    moved.value = ''
    // 同じ記録を開き直しても、欄が作り直されるように、一度閉じる
    editing.value = null
    void nextTick(() => { editing.value = inquiry })
  }
  if (editForm.value) editForm.value.requestClose(show)
  else show()
}

// 編集の欄は、一覧の上に重ねて出す（画面を動かさないので、元の行の場所を見失わない）。
// 重ねている間は、後ろを触れないようにし（inert）、後ろがスクロールしないようにする
const overlay = computed(() => editing.value !== null && !formOpen.value)
watch(overlay, (shown) => { document.documentElement.style.overflow = shown ? 'hidden' : '' })
onUnmounted(() => { document.documentElement.style.overflow = '' })

// この画面で保存・削除した回数。読み直しの返事が、それより古ければ使わない
let changes = 0
const updatedAt = ref('') // 一覧を最後に読めた時刻
const refreshFailed = ref(false)
let refreshing = false

function markUpdated() {
  updatedAt.value = new Intl.DateTimeFormat('ja-JP', { timeZone: 'Asia/Tokyo', hour: '2-digit', minute: '2-digit' })
    .format(new Date())
  refreshFailed.value = false
}

/** 画面に戻った時に、静かに読み直す。打っている欄は変えない。 */
async function refresh() {
  if (refreshing || loading.value || busyId.value !== null || document.visibilityState === 'hidden') return
  refreshing = true
  const before = changes
  try {
    const fresh = await fetchInquiries()
    if (before !== changes) return // 読んでいる間に保存した。古い返事で上書きしない
    items.value = fresh
    listError.value = ''
    markUpdated()
  } catch {
    refreshFailed.value = true // 今の一覧は残す
  } finally {
    refreshing = false
  }
}

/** 返ってきた内容で、一覧の行を置き換える。 */
function replace(inquiry: Inquiry) {
  changes++
  items.value = items.value.map((item) => (item.id === inquiry.id ? inquiry : item))
}

/** 編集の欄を閉じて、カーソルを元の行に戻す。 */
function closeEdit() {
  const id = editing.value?.id
  editing.value = null
  // 続けて登録の欄を開く時は、そちらのカーソルを奪わない
  if (id !== undefined) void nextTick(() => { if (!formOpen.value) list.value?.focusRow(id) })
}

const movedTo = (label: string) => `保存しました。「${label}」に移りました。`

function onEdited(inquiry: Inquiry) {
  const before = items.value.find((item) => item.id === inquiry.id)
  replace(inquiry)
  if (before?.status !== inquiry.status) tellWhere(inquiry, movedTo)
  closeEdit()
}

async function load() {
  loading.value = true
  listError.value = ''
  const known = new Set(items.value.map((item) => item.id))
  try {
    const fresh = await fetchInquiries()
    // 読んでいる間に登録した行は、古い一覧に無くても残す
    const added = items.value.filter((item) => !known.has(item.id) && !fresh.some((f) => f.id === item.id))
    items.value = [...added, ...fresh]
    markUpdated()
  } catch (e) {
    // 理由は短い日本語だけ。内部の情報は出さない
    listError.value = e instanceof ApiError ? e.message : MESSAGE_FAILED
  } finally {
    loading.value = false
  }
}

onMounted(load)
onMounted(() => {
  window.addEventListener('focus', refresh)
  document.addEventListener('visibilitychange', refresh)
})
onUnmounted(() => {
  window.removeEventListener('focus', refresh)
  document.removeEventListener('visibilitychange', refresh)
})
// ログインし直した後に、入口（AuthGate.vue）が呼ぶ
defineExpose({ load })

const busyId = ref<number | null>(null)

/** 完了にする・完了を取り消す。失敗した時は理由を出して、画面が古いかもしれない時は読み直す。 */
async function onStatus(inquiry: Inquiry, action: StatusAction) {
  if (busyId.value !== null) return
  busyId.value = inquiry.id
  notice.value = ''
  moved.value = ''
  try {
    const changed = await changeStatus(inquiry.id, inquiry.version, action)
    replace(changed)
    tellWhere(changed, movedTo)
  } catch (e) {
    const stale = e instanceof StaleError
    if (stale) notice.value = 'ほかで変更されていたため、できませんでした。下の一覧を確かめて、もう一度押してください。'
    else notice.value = e instanceof ApiError ? e.message : MESSAGE_FAILED
    if (stale || e instanceof GoneError || e instanceof UncertainError) await load()
  } finally {
    busyId.value = null
    // 押したボタンは消えることがあるので、行にカーソルを戻す。
    // ただし、返事を待つ間に登録や編集の欄に移っていたら、奪わない（打っている途中の文字が失われる）
    void nextTick(() => {
      const active = document.activeElement
      if (!active || active === document.body || active.closest('table')) list.value?.focusRow(inquiry.id)
    })
  }
}

/** 削除する（確認は、一覧の中で済んでいる）。 */
async function onRemove(inquiry: Inquiry) {
  if (busyId.value !== null) return
  busyId.value = inquiry.id
  notice.value = ''
  moved.value = ''
  const drop = () => {
    changes++
    items.value = items.value.filter((item) => item.id !== inquiry.id)
  }
  try {
    await deleteInquiry(inquiry.id, inquiry.version)
    drop()
    notice.value = '削除しました。'
  } catch (e) {
    if (e instanceof GoneError) drop() // ほかで先に消されていた
    const stale = e instanceof StaleError
    if (stale) notice.value = 'ほかで変更されていたため、削除していません。下の一覧を確かめて、もう一度押してください。'
    else notice.value = e instanceof ApiError ? e.message : MESSAGE_FAILED
    if (stale || e instanceof UncertainError) await load()
  } finally {
    busyId.value = null
    void nextTick(() => {
      const active = document.activeElement
      if (!active || active === document.body || active.closest('table')) list.value?.focusRow(inquiry.id)
    })
  }
}

/** 登録できたら、返ってきた 1 件を先頭（新しい順）に足して、入力欄を閉じる。 */
function onSaved(inquiry: Inquiry) {
  changes++
  // 返事より先に読み直していた時に、同じ行が 2 つにならないようにする
  items.value = [inquiry, ...items.value.filter((item) => item.id !== inquiry.id)]
  closeForm()
  tellWhere(inquiry, (label) => `登録しました。「${label}」にあります。`)
  // 一覧が読めていないままだと、この 1 件しか無いように見える。読み直す
  if (listError.value) void load()
}

/** 返事が来なかった。保存されたかもしれないので、閉じて、一覧を読み直して確かめてもらう。 */
async function onUncertain() {
  notice.value = MESSAGE_UNCERTAIN
  closeForm()
  await load()
}

/** 返事を待つ間に閉じた。返事（成功でも失敗でも）の後に読み直す。先に読むと、保存の前の一覧になる。 */
async function onAbandon(pending: Promise<unknown>, close: () => void = closeForm) {
  notice.value = MESSAGE_UNCERTAIN
  loading.value = true
  close()
  await pending.catch(() => {}) // 結果は、読み直した一覧で確かめる
  await load()
}
</script>

<template>
  <div class="wrap">
    <div
      class="brand"
      :inert="overlay || undefined"
    >
      <!-- 千両（せんりょう）。縁のぎざぎざした葉の上に、赤い実がまとまって付く。このアプリのために描いた絵 -->
      <svg
        viewBox="0 0 64 64"
        aria-hidden="true"
      >
        <defs>
          <g id="senryo-leaf">
            <path
              d="M0 0C4-5 8-7.5 13-7.6l1.4-.8 1.2 1.1 2.4-.2 1 1.2 2.4.3.9 1.3C25.5-3 28.500-1 31 0c-2.500 1-5.500 3-8.700 4.700l-.9 1.3-2.4.3-1 1.2-2.4-.2-1.2 1.1-1.4-.8C8 7.5 4 5 0 0z"
              fill="#2f8a4c"
            />
            <path
              d="M2 0h22"
              stroke="#a9d3a0"
              stroke-width="1"
              stroke-linecap="round"
            />
          </g>
        </defs>
        <path
          d="M32 38v22"
          stroke="#6b7f45"
          stroke-width="3"
          stroke-linecap="round"
        />
        <use
          href="#senryo-leaf"
          transform="translate(32 39) rotate(-18)"
        />
        <use
          href="#senryo-leaf"
          transform="translate(32 39) rotate(198)"
        />
        <use
          href="#senryo-leaf"
          transform="translate(32 41) rotate(34)"
        />
        <use
          href="#senryo-leaf"
          transform="translate(32 41) rotate(146)"
        />
        <path
          d="M32 39L22 24M32 39l-3-23M32 39l8-22M32 39l12-12"
          stroke="#6b7f45"
          stroke-width="1.5"
        />
        <g fill="#d8342c">
          <circle
            cx="22"
            cy="24"
            r="5.5"
          />
          <circle
            cx="29"
            cy="15"
            r="5.5"
          />
          <circle
            cx="40"
            cy="16"
            r="5.5"
          />
          <circle
            cx="44"
            cy="26"
            r="5.5"
          />
          <circle
            cx="33"
            cy="25"
            r="6"
          />
        </g>
        <g fill="#fff"><circle
          cx="20"
          cy="22"
          r="1.3"
        /><circle
          cx="27"
          cy="13"
          r="1.3"
        /><circle
          cx="38"
          cy="14"
          r="1.3"
        /><circle
          cx="42"
          cy="24"
          r="1.3"
        /><circle
          cx="31"
          cy="23"
          r="1.4"
        /></g>
      </svg>
      <h1>架空フラワー こもれび<span class="note">（架空の店）</span></h1>
      <slot name="staff" />
      <div class="end">
        <slot name="header" />
      </div>
    </div>

    <slot name="banner" />

    <main>
      <div
        :class="['actions', { stuck: !formOpen }]"
        :inert="overlay || undefined"
      >
        <span
          v-if="updatedAt"
          class="note updated"
          data-testid="updated"
        >最終更新 {{ updatedAt }}{{ refreshFailed ? '（最新の内容を読み込めませんでした）' : '' }}</span>
        <span
          class="note narrow-only"
          data-testid="view-only"
        >この幅は見るだけです。書き換えはパソコンで</span>
        <button
          v-if="!formOpen"
          ref="openButton"
          type="button"
          class="primary pc-only"
          data-testid="open-form"
          @click="openForm"
        >
          ＋ 登録
        </button>
      </div>

      <p
        v-if="notice || moved"
        class="notice"
        role="status"
        data-testid="notice"
      >
        {{ notice || moved }}
      </p>

      <InquiryForm
        v-if="formOpen"
        ref="entryForm"
        :receiver="receiver"
        :history="items"
        @saved="onSaved"
        @cancel="closeForm"
        @uncertain="onUncertain"
        @abandon="onAbandon"
      />

      <div
        v-if="editing && !formOpen"
        class="overlay"
      >
        <!-- 電話が来たらすぐ押せるように、カードの外の上（「＋ 登録」と同じ場所と大きさ）に置く -->
        <button
          type="button"
          class="call pc-only"
          data-testid="register-from-edit"
          @click="openForm"
        >
          ＋ 登録（電話が来た）
        </button>
        <div class="sheet">
          <InquiryEditForm
            ref="editForm"
            :key="editing.id"
            :item="editing"
            @saved="onEdited"
            @refreshed="replace"
            @closed="closeEdit"
            @abandon="(pending: Promise<unknown>) => onAbandon(pending, closeEdit)"
          />
        </div>
      </div>

      <InquiryList
        ref="list"
        v-model:tab="tab"
        :inert="overlay || undefined"
        :items="items"
        :loading="loading"
        :error="listError"
        :can-edit="!formOpen"
        :editing-id="formOpen ? null : editing?.id"
        :busy-id="busyId"
        @edit="startEdit"
        @back-to-form="entryForm?.resume()"
        @status="onStatus"
        @remove="onRemove"
      />
    </main>
  </div>
</template>

<style scoped>
/* 一覧は横に広く使う。登録と編集の欄は、目を大きく動かさないよう今の幅のまま */
.wrap { max-width: 1400px; margin: 0 auto; padding: 12px; }
.brand { position: relative; display: flex; flex-wrap: wrap; align-items: center; gap: 10px; background: var(--head); border: 1px solid var(--line); border-radius: 18px; padding: 10px 18px; margin-bottom: 12px; }
.brand svg { width: 46px; height: 46px; margin: -4px 0; flex: none; opacity: 0.6; } /* 絵は淡くして、店名やボタンより目立たせない */
.brand h1 { margin: 0; font-size: 1.15em; }
/* 右端は「名前の管理」（StaffPicker.vue）とログアウト。幅が狭くて前者が無い時は、これが右に寄る */
.end { order: 2; flex: none; }
@media (max-width: 700px) { .end { margin-left: auto; } }
/* 「＋ 登録」は、電話が鳴ってすぐ押せるように、真ん中に大きく置く */
.actions { display: grid; grid-template-columns: 1fr auto 1fr; align-items: center; gap: 10px; min-height: 64px; }
.actions > * { grid-row: 1; }
/* 登録の欄を開いている間はボタンが無いので、場所を空けない（欄を上に詰める） */
.actions:not(.stuck) { min-height: 0; }
/* 下にスクロールしていても、すぐ押せるように、上に残す（登録の欄を開いている間は、ボタンが無いので残さない） */
.actions.stuck { position: sticky; top: 0; z-index: 8; background: var(--bg); padding: 4px 0; }
/* 重ねている間は、後ろの「＋ 登録」を隠す（ボタンが 2 つあるように見えないように） */
.actions[inert] .primary { visibility: hidden; }
/* 編集の欄を重ねる幕。欄が画面より長い時は、カードの所だけがスクロールする（上のボタンは動かない） */
/* ボタンとカードは、まとめて上下の真ん中（上と下のすき間が同じ） */
.overlay { position: fixed; inset: 0; z-index: 20; display: flex; flex-direction: column; justify-content: center; gap: 10px; padding: 12px; background: rgb(0 0 0 / 45%); }
.sheet { flex: 0 1 auto; min-height: 0; overflow-y: auto; overscroll-behavior: contain; }
.call { flex: none; align-self: center; min-width: min(560px, 90vw); min-height: 64px; border: 5px solid var(--main); background: var(--panel); font-size: 1.35em; font-weight: bold; }
@media (max-width: 700px) { .actions.stuck { position: static; } }
.updated { grid-column: 1; }
/* 指（タッチパッド）でも狙いやすいように、横に長くする。2 つの「＋ 登録」は同じ幅 */
.actions .primary { grid-column: 2; min-width: min(560px, 50vw); min-height: 64px; font-size: 1.35em; font-weight: bold; }
.actions .narrow-only { grid-column: 3; justify-self: end; }
.notice { margin: 10px 0; padding: 10px 14px; border: 1px solid var(--button-line); border-radius: 12px; background: var(--hold); font-weight: bold; }
</style>
