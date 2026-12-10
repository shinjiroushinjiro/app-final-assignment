<script setup lang="ts">
import { computed, nextTick, ref } from 'vue'
import type { Inquiry, InquiryStatus, StatusAction } from './api'
import { dueLabel, inTab, sortForList, STATUS_LABELS, TABS, type Tab } from './order'
import { formatPickup, formatReceived, METHOD_LABELS, missingFields, todayInJapan, WAY_LABELS } from './text'
import TodayClock from './TodayClock.vue'

const props = defineProps<{
  items: Inquiry[]
  loading: boolean
  error: string
  canEdit: boolean // 登録の欄を開いている間は、編集を始めない
  editingId?: number | null // 編集の欄を開いている記録（状態のボタンを止める）
  busyId?: number | null // 状態を変えている途中の記録（二重に押せないように）
}>()
const emit = defineEmits<{
  edit: [inquiry: Inquiry]
  backToForm: [] // 開いている登録の欄へ戻る
  status: [inquiry: Inquiry, action: StatusAction]
  remove: [inquiry: Inquiry]
}>()

const confirmingId = ref<number | null>(null) // 削除の確認を出している記録

/** 削除の前に確かめる。カーソルは、消さない方（やめる）に置く。 */
function askDelete(id: number) {
  confirmingId.value = id
  void nextTick(() => table.value?.querySelector<HTMLButtonElement>('[data-testid="delete-no"]')?.focus())
}

function keepRecord() {
  confirmingId.value = null
  void nextTick(() => table.value?.querySelector<HTMLButtonElement>('[data-testid="delete"]')?.focus())
}

function confirmDelete(item: Inquiry) {
  confirmingId.value = null
  emit('remove', item)
}

/** まだ渡していない記録だけ、取りやめにできる。 */
const canCancel = (item: Inquiry) => ['ON_HOLD', 'ACCEPTED', 'CONSULTING'].includes(item.status)

const openId = ref<number | null>(null)
const table = ref<HTMLTableElement | null>(null)
const tabs = ref<HTMLElement | null>(null)
const tab = defineModel<Tab>('tab', { default: 'ALL' })
const doneOpen = ref(false) // 「すべて」の下の、完了のたたみ

// 画面を描くたびに、日本時間の今日で分ける
const today = computed(() => (props.items, todayInJapan()))
const shown = computed(() => sortForList(props.items.filter((item) => inTab(item.status, tab.value)), today.value))
const done = computed(() => (tab.value === 'ALL' ? sortForList(props.items.filter((i) => i.status === 'DONE'), today.value) : []))
const rows = computed(() => (doneOpen.value ? [...shown.value, ...done.value] : shown.value))
const countOf = (key: Tab) => props.items.filter((item) => inTab(item.status, key)).length
const tabLabel = (key: Tab) => (key === 'ALL' ? 'すべて' : STATUS_LABELS[key])

function toggle(id: number) {
  openId.value = openId.value === id ? null : id
  confirmingId.value = null
}

/** 保存や「やめる」の後、開いていた行にカーソルを戻す。 */
function focusRow(id: number) {
  const row = table.value?.querySelector<HTMLButtonElement>(`[data-row="${id}"]`)
  // 行がほかのタブに移った時は、今のタブにカーソルを置く
  ;(row ?? tabs.value?.querySelector<HTMLButtonElement>('[aria-pressed="true"]'))?.focus()
}
defineExpose({ focusRow })

const addressOf = (item: Inquiry) =>
  [item.postalCode && `〒${item.postalCode}`, item.prefecture, item.city, item.building].filter(Boolean).join(' ')

// 行に出ている項目は、ここに重ねて出さない。行に無い中身だけ（あるものだけ）
const detailOf = (item: Inquiry): [string, string | null | undefined][] => [
  ...(item.receiveWay === 'DELIVERY' ? [['お届け先', addressOf(item)] as [string, string]] : []),
  ...(item.cardMessage ? [['メッセージカード', item.cardMessage] as [string, string]] : []),
  ...(item.callMemo ? [['電話のメモ', item.callMemo] as [string, string]] : []),
  ...(item.memo ? [['メモ', item.memo] as [string, string]] : []),
]

const needed = (item: Inquiry) => missingFields({ ...item, name: item.customerName })

// 渡し終えた記録には、電話の行を出さない
// 行には「あり・なし」だけを出し、中身は開いて読む。「あり」の赤い線は忘れないためなので、完了には付けない
const flagsOf = (item: Inquiry) => [
  { key: 'card', label: 'カード', has: !!item.cardMessage },
  { key: 'call', label: '電話', has: !!item.callRequested },
  { key: 'memo', label: 'メモ', has: !!item.memo },
]

// 状態は、色と文字の両方で示す（色だけにしない）
const STATUS_CSS: Record<InquiryStatus, string> = {
  ON_HOLD: 's-hold', CONSULTING: 's-consult', ACCEPTED: 's-accept', UNPAID: 's-unpaid', DONE: 's-done',
}

function statusOf(status: InquiryStatus) {
  // 知らない状態が来ても、画面を壊さない（文字をそのまま見せる）
  return { label: STATUS_LABELS[status] ?? String(status), css: STATUS_CSS[status] ?? 's-done' }
}
</script>

<template>
  <section aria-label="問い合わせの一覧">
    <!-- 見出しと一覧を、1 枚の書類のようにつなげる（押せるボタンに見えないよう、見出しにする） -->
    <div
      ref="tabs"
      class="tabs"
    >
      <button
        v-for="key in TABS"
        :key="key"
        type="button"
        class="tab"
        :data-tab="key"
        :aria-pressed="tab === key"
        @click="tab = key"
      >
        {{ tabLabel(key) }}<span v-if="!loading && !error">（{{ countOf(key) }}）</span>
      </button>
      <TodayClock />
    </div>
    <div class="list">
      <p
        v-if="loading"
        class="empty"
        role="status"
      >
        読み込んでいます…
      </p>
      <p
        v-if="!loading && error"
        class="empty error"
        role="alert"
        data-testid="list-error"
      >
        {{ error }}
      </p>
      <p
        v-if="!loading && !error && items.length === 0"
        class="empty"
        data-testid="empty"
      >
        まだ問い合わせはありません。<span class="pc-only">「＋ 登録」から残せます。</span>
      </p>
      <p
        v-if="!loading && items.length > 0 && shown.length === 0 && done.length === 0"
        class="empty"
        data-testid="empty-tab"
      >
        この一覧には、問い合わせはありません。
      </p>
      <!-- 読めなかった時も、今登録した行は見せる（保存できたことが分かるように） -->
      <table
        v-if="!loading && (shown.length > 0 || done.length > 0)"
        ref="table"
      >
        <thead>
          <tr>
            <th scope="col">
              状態
            </th>
            <th scope="col">
              お名前
            </th>
            <th scope="col">
              電話番号
            </th>
            <th scope="col">
              用件
            </th>
            <th scope="col">
              予算
            </th>
            <th scope="col">
              受取日時
            </th>
            <th scope="col">
              受け取り
            </th>
            <th scope="col">
              支払い方法
            </th>
            <th scope="col">
              支払い
            </th>
            <th scope="col">
              カード
            </th>
            <th scope="col">
              電話
            </th>
            <th scope="col">
              メモ
            </th>
          </tr>
        </thead>
        <tbody>
          <template
            v-for="(item, index) in rows"
            :key="item.id"
          >
            <!-- 「すべて」では、完了を下にたたむ -->
            <tr
              v-if="done.length && index === shown.length"
              class="fold"
            >
              <td colspan="12">
                <button
                  type="button"
                  data-testid="done-fold"
                  aria-expanded="true"
                  @click="doneOpen = false"
                >
                  ▼ 完了（{{ done.length }} 件）
                </button>
              </td>
            </tr>
            <!-- 行のどこを押しても開く。キーボードでは、名前のボタンで開く（その押下も、行に届く） -->
            <tr
              :class="['row', `r-${statusOf(item.status).css}`, { open: openId === item.id, late: dueLabel(item, today) === '期限切れ', today: dueLabel(item, today) === '今日' }]"
              data-testid="row"
              @click="toggle(item.id)"
            >
              <td data-head="状態">
                <span :class="['badge', statusOf(item.status).css]">{{ statusOf(item.status).label }}</span>
                <span
                  v-if="item.cancelled"
                  class="cancelled"
                  data-testid="cancelled"
                >取りやめ</span>
              </td>
              <!-- 名前が空の行は、薄い字で「（名前なし）」と出す（空欄だと、読み込み中か消えたのか迷うため） -->
              <td data-head="お名前">
                <button
                  type="button"
                  class="opener"
                  :data-row="item.id"
                  :aria-expanded="openId === item.id"
                >
                  <span
                    v-if="item.customerName"
                    data-testid="name"
                  >{{ item.customerName }}</span>
                  <span
                    v-else
                    class="note"
                    data-testid="no-name"
                  >（名前なし）</span>
                  <span aria-hidden="true">{{ openId === item.id ? ' ▲' : ' ▼' }}</span>
                </button>
              </td>
              <td
                data-testid="phone"
                data-head="電話番号"
              >
                {{ item.phone }}
              </td>
              <!-- 用件は 10 文字ほどで折り返し、下に伸ばして全部見せる -->
              <td data-head="用件">
                <span :class="['request', { blank: !item.requestDetail }]">{{ item.requestDetail || '未記入' }}</span>
              </td>
              <td
                :class="{ blank: !item.budget }"
                data-label="予算"
                data-head="予算"
              >
                {{ item.budget || '未記入' }}
              </td>
              <td
                class="pickup"
                data-head="受取日時"
              >
                <!-- 今日は受取日時に赤の下線。過ぎたら、札と受取日時の赤枠に強める。
                     言葉は画面に出さず（欄の間が空くため）、読み上げと、合わせた時の説明に残す -->
                <span
                  :class="['when', { blank: !item.pickupDate && !item.pickupTime }]"
                  :title="dueLabel(item, today) ? (dueLabel(item, today) === '今日' ? '今日が受取日です' : '受取日を過ぎています') : undefined"
                >
                  <strong
                    v-if="dueLabel(item, today)"
                    class="sr-only"
                    data-testid="due"
                  >{{ dueLabel(item, today) }}</strong>
                  {{ formatPickup(item.pickupDate, item.pickupTime) }}
                </span>
              </td>
              <td
                :class="{ blank: !item.receiveWay }"
                data-label="受け取り"
                data-head="受け取り"
              >
                <!-- 配達は、開くとお届け先がある。「あり」と同じ赤い線で知らせる（完了には付けない） -->
                <span :class="{ mark: item.receiveWay === 'DELIVERY' && item.status !== 'DONE' }">{{ WAY_LABELS[item.receiveWay ?? ''] || '未記入' }}</span>
              </td>
              <td
                :class="{ blank: !item.paymentMethod }"
                data-label="支払い方法"
                data-head="支払い方法"
              >
                {{ METHOD_LABELS[item.paymentMethod ?? ''] || '未記入' }}
              </td>
              <!-- 支払いの列は、色を付けない（要件定義書 12 章） -->
              <td
                data-testid="paid"
                data-label="支払い"
                data-head="支払い"
              >
                {{ item.paid ? '済み' : 'まだ' }}
              </td>
              <td
                v-for="flag in flagsOf(item)"
                :key="flag.key"
                :data-label="flag.label"
                :data-head="flag.label"
                :data-testid="`has-${flag.key}`"
              >
                <span :class="{ mark: flag.has && item.status !== 'DONE' }">{{ flag.has ? 'あり' : 'なし' }}</span>
              </td>
            </tr>
            <tr
              v-if="openId === item.id"
              :class="['detail', `r-${statusOf(item.status).css}`]"
              data-testid="detail"
            >
              <td colspan="12">
                <div class="contents">
                  <dl>
                    <template
                      v-for="[label, value] in detailOf(item)"
                      :key="label"
                    >
                      <dt>{{ label }}</dt>
                      <dd>{{ value || '未記入' }}</dd>
                    </template>
                  </dl>
                  <!-- 受けた日時と人は、あまり使わないので、右上に小さく（メモなどと並べない） -->
                  <p class="received">
                    受けた日時: {{ formatReceived(item.receivedAt) }}<br>
                    受けた人: {{ item.receivedBy || '未記入' }}
                  </p>
                </div>
                <p
                  v-if="item.status === 'ON_HOLD' && !item.callRequested && needed(item).length"
                  class="need"
                  data-testid="need-row"
                >
                  ※ 受付中にするには、「編集」を押して次の欄を入力してください: {{ needed(item).join('・') }}
                </p>
                <p
                  v-if="item.status === 'UNPAID'"
                  class="need unpaid-note"
                  data-testid="unpaid-note"
                >
                  未払いのため完了にできません。支払いを「済み」にして保存すると、受付中に戻ります。
                </p>
                <div class="buttons pc-only">
                  <button
                    v-if="item.status === 'ACCEPTED'"
                    type="button"
                    class="primary"
                    data-testid="complete"
                    :disabled="item.id === editingId || item.id === busyId"
                    @click="emit('status', item, 'complete')"
                  >
                    {{ item.id === busyId ? '保存中…' : item.paid ? '完了' : '完了（未支払い）' }}
                  </button>
                  <!-- 登録の欄を開いている間は、編集の代わりに、そこへ戻るボタンを出す -->
                  <button
                    v-if="canEdit"
                    type="button"
                    data-testid="edit"
                    :disabled="item.id === busyId"
                    @click="emit('edit', item)"
                  >
                    編集
                  </button>
                  <span
                    v-else
                    class="back-box"
                  >
                    <button
                      type="button"
                      class="soft-pink"
                      data-testid="back-to-form"
                      :aria-describedby="`back-hint-${item.id}`"
                      @click="emit('backToForm')"
                    >
                      登録の欄に戻る
                    </button>
                    <!-- カーソルを合わせた時（キーボードで選んだ時も）だけ、すぐ上に出す -->
                    <span
                      :id="`back-hint-${item.id}`"
                      class="hint"
                      role="tooltip"
                    >先に、電話の登録を済ませてください</span>
                  </span>
                  <button
                    v-if="item.status === 'DONE' || item.status === 'UNPAID'"
                    type="button"
                    data-testid="reopen"
                    :disabled="item.id === editingId || item.id === busyId"
                    @click="emit('status', item, 'reopen')"
                  >
                    {{ item.id === busyId ? '保存中…' : '完了を取り消す' }}
                  </button>
                  <!-- 押し間違えないよう、取りやめと削除は右に離して置く -->
                  <span class="spacer" />
                  <button
                    v-if="canCancel(item)"
                    type="button"
                    class="soft-pink"
                    data-testid="cancel-order"
                    :disabled="item.id === editingId || item.id === busyId"
                    @click="emit('status', item, 'cancel')"
                  >
                    注文の取りやめ
                  </button>
                  <button
                    type="button"
                    class="dark"
                    data-testid="delete"
                    :disabled="item.id === editingId || item.id === busyId"
                    @click="askDelete(item.id)"
                  >
                    記録を削除
                  </button>
                </div>
                <div
                  v-if="confirmingId === item.id"
                  class="confirm pc-only"
                  role="alertdialog"
                  aria-label="削除の確認"
                  @keydown.esc="keepRecord"
                >
                  <p>{{ item.customerName || '（名前なし）' }}（{{ item.phone }}）を削除します。元に戻せません。</p>
                  <button
                    type="button"
                    class="danger"
                    data-testid="delete-yes"
                    @click="confirmDelete(item)"
                  >
                    削除する
                  </button>
                  <button
                    type="button"
                    data-testid="delete-no"
                    @click="keepRecord"
                  >
                    やめる
                  </button>
                </div>
              </td>
            </tr>
          </template>
          <tr
            v-if="done.length && !doneOpen"
            class="fold"
          >
            <td colspan="12">
              <button
                type="button"
                data-testid="done-fold"
                aria-expanded="false"
                @click="doneOpen = true"
              >
                ▶ 完了（{{ done.length }} 件）
              </button>
            </td>
          </tr>
        </tbody>
      </table>
    </div>
  </section>
</template>

<style scoped>
.tabs { display: flex; flex-wrap: wrap; align-items: flex-end; gap: 4px; margin: 14px 0 0; }
.tab { padding: 6px 14px; border-bottom: 0; border-radius: 10px 10px 0 0; background: var(--soft); }
.tab[aria-pressed="true"] { background: var(--main); border-color: var(--main); color: #fff; font-weight: bold; }
.today .when { text-decoration: underline 2px var(--unpaid-text); text-underline-offset: 5px; }
.when { position: relative; display: inline-block; }
.late .badge, .late .when { border: 2px solid var(--unpaid-text); border-radius: 6px; }
.late .when { padding: 2px 6px; }
.sr-only { position: absolute; width: 1px; height: 1px; margin: 0; padding: 0; border: 0; overflow: hidden; clip-path: inset(50%); white-space: nowrap; }
.fold td { background: var(--head); padding: 4px 10px; }
.fold button { border: 0; background: transparent; }
.list { border: 3px solid var(--main); border-radius: 0 10px 10px 10px; background: var(--panel); min-height: 80px; }
.empty { margin: 0; padding: 22px 16px; }
table { width: 100%; border-collapse: collapse; }
th { text-align: left; padding: 8px 6px; font-size: 0.85em; font-weight: normal; color: var(--sub); border-bottom: 1px solid var(--line); white-space: nowrap; }
td { padding: 10px 6px; border-bottom: 1px solid var(--line); overflow-wrap: anywhere; }
/* カーソルやキーボードのある行と、詳細を開いている行は、その状態の薄い色にして、横に目で追えるようにする */
.row.r-s-hold:is(:hover, :focus-within, .open) { background: color-mix(in srgb, var(--hold) 55%, var(--panel)); }
.row.r-s-consult:is(:hover, :focus-within, .open) { background: color-mix(in srgb, var(--consult) 55%, var(--panel)); }
.row.r-s-accept:is(:hover, :focus-within, .open) { background: color-mix(in srgb, var(--accept) 55%, var(--panel)); }
.row.r-s-unpaid:is(:hover, :focus-within, .open) { background: color-mix(in srgb, var(--unpaid) 55%, var(--panel)); }
.row.r-s-done:is(:hover, :focus-within, .open) { background: color-mix(in srgb, var(--done) 55%, var(--panel)); }
/* 「あり」の忘れ防止の線。強くしすぎない */
.mark { text-decoration: underline 2px color-mix(in srgb, var(--unpaid-text) 70%, transparent); text-underline-offset: 5px; }
tr:last-child td { border-bottom: 0; }
.row { cursor: pointer; }
.opener { border: 0; border-radius: 6px; padding: 0 4px; background: transparent; text-align: left; }
/* 開いた中は、その記録の状態の色にする（どの行の中身かが分かる） */
.detail.r-s-hold td { background: color-mix(in srgb, var(--hold) 55%, var(--panel)); }
.detail.r-s-consult td { background: color-mix(in srgb, var(--consult) 55%, var(--panel)); }
.detail.r-s-accept td { background: color-mix(in srgb, var(--accept) 55%, var(--panel)); }
.detail.r-s-unpaid td { background: color-mix(in srgb, var(--unpaid) 55%, var(--panel)); }
.detail.r-s-done td { background: color-mix(in srgb, var(--done) 55%, var(--panel)); }
/* 取りやめはピンク、削除はログアウトと同じ濃い灰色（押す前に気づける） */
.soft-pink { background: #fbdce8; border-color: #e5a3bd; }
.dark { background: #4a4a4a; border-color: #4a4a4a; color: #fff; font-weight: bold; }
.contents { display: flex; flex-wrap: wrap; align-items: flex-start; justify-content: space-between; gap: 8px 24px; }
.contents dl { flex: 1; min-width: 0; }
.received { margin: 0 0 0 auto; text-align: right; font-size: 0.85em; color: var(--sub); }
dl { display: grid; grid-template-columns: max-content minmax(0, 1fr); gap: 4px 14px; margin: 0 0 10px; }
dt { color: var(--sub); font-size: 0.85em; }
dd { margin: 0; overflow-wrap: anywhere; white-space: pre-wrap; }
.request { display: inline-block; width: max-content; max-width: 10em; overflow-wrap: anywhere; }
/* 「未記入」は薄い字にして、入っている値より目立たせない */
.blank { color: var(--sub); }
.need { margin: 0 0 10px; font-size: 0.85em; color: var(--sub); }
/* 短い値の欄は折り返さない（「なし」が縦に割れないように）。長くなる名前・用件・予算に幅を回す */
.row td:first-child, td[data-testid="phone"], td[data-label]:not([data-label="予算"]), .pickup { white-space: nowrap; }
/* お名前は 10 文字までなので、1 行に収まる幅を取る（前からある長い名前は折り返す） */
@media (min-width: 1201px) { .opener { display: inline-block; min-width: 11.5em; } }
/* 下の方の行でも、どの欄か分かるように、カーソルのある行には見出しを薄い字で出す。
   場所は最初から空けておく（出た時に行が動かないように） */
@media (min-width: 1201px) {
  .row td { position: relative; padding-top: 20px; padding-bottom: 4px; }
  /* 一度に多くの件が見えるように、名前のボタンを低くする（押す所は行の全体） */
  .opener { min-height: 30px; padding-block: 0; }
  .row td::before { content: attr(data-head); position: absolute; top: 3px; left: 6px; font-size: 0.75em; color: var(--sub); white-space: nowrap; visibility: hidden; }
  .row:is(:hover, :focus-within, .open) td::before { visibility: visible; }
}
/* 横に並びきらない幅では、1 件を折り返して積む。列の見出しは出さない */
@media (max-width: 1200px) {
  thead { display: none; }
  table, tbody, .detail, .detail td, .fold, .fold td { display: block; }
  .row { display: flex; flex-wrap: wrap; align-items: baseline; gap: 4px 16px; padding: 10px; border-bottom: 1px solid var(--line); }
  .row td { padding: 0; border: 0; }
  td[data-label]::before { content: attr(data-label) ": "; font-size: 0.85em; color: var(--sub); } /* 見出しが無いので、何の値かを添える */
}
/* スマホの幅では、1 行目を「状態とお名前」にそろえる（長い名前が下の段に落ちて、札と高さがずれないように） */
@media (max-width: 700px) {
  .row td[data-head="お名前"] { flex: 1 1 0; min-width: 6em; }
  .row td[data-testid="phone"] { flex-basis: 100%; }
  /* 長い名前が 2 行になっても、札は 1 行目にそろえる（ふつうのボタンは、最後の行にそろってしまう） */
  .opener { display: inline-flex; align-items: baseline; gap: 0.3em; min-height: 0; } /* 押す所は行の全体なので、低くてよい */
}
.badge { display: inline-block; padding: 2px 10px; border-radius: 6px; font-weight: bold; text-align: center; }
.s-hold { background: var(--hold); }
.s-consult { background: var(--consult); }
.s-accept { background: var(--accept); }
.s-done { background: var(--done); }
.s-unpaid { background: var(--unpaid); color: var(--unpaid-text); }
.buttons { display: flex; flex-wrap: wrap; gap: 8px; }
.back-box { position: relative; }
/* 上のメモなどに重ねないように、ボタンの右の空いた所に出す */
.hint { position: absolute; z-index: 6; left: calc(100% + 10px); top: 50%; transform: translateY(-50%); padding: 8px 12px; background: var(--panel); border: 2px solid #e5a3bd; border-radius: 12px; box-shadow: 0 6px 18px rgb(0 0 0 / 18%); font-size: 0.85em; white-space: nowrap; visibility: hidden; pointer-events: none; } /* 隣のボタンに重なっても、押すのを邪魔しない */
.back-box:hover .hint, .back-box:focus-within .hint { visibility: visible; }
.spacer { margin-left: auto; }
.cancelled { display: inline-block; margin-left: 6px; padding: 1px 6px; border: 1px solid var(--sub); border-radius: 6px; font-size: 0.8em; }
.confirm { display: flex; flex-wrap: wrap; gap: 8px; align-items: center; margin-top: 10px; padding: 10px 14px; border: 2px solid var(--unpaid-text); border-radius: 12px; background: var(--panel); }
.confirm p { flex-basis: 100%; margin: 0; font-weight: bold; }
.danger { border-color: var(--unpaid-text); color: var(--unpaid-text); font-weight: bold; }
.unpaid-note { color: var(--unpaid-text); }
</style>
