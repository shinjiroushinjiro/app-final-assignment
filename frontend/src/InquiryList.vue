<script setup lang="ts">
import type { Inquiry, InquiryStatus } from './api'
import { formatReceived } from './text'

defineProps<{
  items: Inquiry[]
  loading: boolean
  error: string
}>()

// 状態は、色と文字の両方で示す（色だけにしない）
const STATUS: Record<InquiryStatus, { label: string; css: string }> = {
  ON_HOLD: { label: '保留', css: 's-hold' },
  CONSULTING: { label: '相談中', css: 's-consult' },
  ACCEPTED: { label: '受付中', css: 's-accept' },
  DONE: { label: '完了', css: 's-done' },
}

function statusOf(status: InquiryStatus) {
  // 知らない状態が来ても、画面を壊さない（文字をそのまま見せる）
  return STATUS[status] ?? { label: String(status), css: 's-done' }
}
</script>

<template>
  <section aria-label="問い合わせの一覧">
    <!-- 見出しと一覧を、1 枚の書類のようにつなげる（押せるボタンに見えないよう、見出しにする） -->
    <h2 class="tab">
      すべて<span v-if="!loading && !error">（{{ items.length }} 件）</span>
    </h2>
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
        まだ問い合わせはありません。「＋ 登録」から残せます。
      </p>
      <!-- 読めなかった時も、今登録した行は見せる（保存できたことが分かるように） -->
      <table v-if="!loading && items.length > 0">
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
              受けた日時
            </th>
          </tr>
        </thead>
        <tbody>
          <tr
            v-for="item in items"
            :key="item.id"
            data-testid="row"
          >
            <td>
              <span :class="['badge', statusOf(item.status).css]">{{ statusOf(item.status).label }}</span>
            </td>
            <!-- 名前が空の行は、薄い字で「（名前なし）」と出す（空欄だと、読み込み中か消えたのか迷うため） -->
            <td>
              <span
                v-if="item.customerName"
                data-testid="name"
              >{{ item.customerName }}</span>
              <span
                v-else
                class="note"
                data-testid="no-name"
              >（名前なし）</span>
            </td>
            <td data-testid="phone">
              {{ item.phone }}
            </td>
            <td>{{ formatReceived(item.receivedAt) }}</td>
          </tr>
        </tbody>
      </table>
    </div>
  </section>
</template>

<style scoped>
.tab { display: inline-block; margin: 14px 0 0; padding: 6px 18px; font-size: 1em; font-weight: bold; background: var(--main); color: #fff; border-radius: 10px 10px 0 0; }
.list { border: 3px solid var(--main); border-radius: 0 10px 10px 10px; background: var(--panel); min-height: 80px; }
.empty { margin: 0; padding: 22px 16px; }
table { width: 100%; border-collapse: collapse; }
th { text-align: left; padding: 8px 10px; font-size: 0.85em; font-weight: normal; color: var(--sub); border-bottom: 1px solid var(--line); }
td { padding: 10px; border-bottom: 1px solid var(--line); overflow-wrap: anywhere; }
tr:last-child td { border-bottom: 0; }
.badge { display: inline-block; padding: 2px 10px; border-radius: 6px; font-weight: bold; text-align: center; }
.s-hold { background: var(--hold); }
.s-consult { background: var(--consult); }
.s-accept { background: var(--accept); }
.s-done { background: var(--done); }
</style>
