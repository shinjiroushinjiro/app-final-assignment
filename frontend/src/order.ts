// 一覧の分け方と並べ方（要件定義書 6 章）。
import type { Inquiry, InquiryStatus } from './api'

export type Tab = 'ALL' | InquiryStatus

/** タブの並び（左から）。 */
export const TABS: Tab[] = ['ALL', 'ACCEPTED', 'ON_HOLD', 'CONSULTING', 'UNPAID', 'DONE']

export const STATUS_LABELS: Record<InquiryStatus, string> = {
  ON_HOLD: '保留', CONSULTING: '相談中', ACCEPTED: '受付中', UNPAID: '未払い', DONE: '完了',
}

/** そのタブに出る状態か。「すべて」は、完了を含めない（完了は下にたたむ）。 */
export const inTab = (status: InquiryStatus, tab: Tab) => (tab === 'ALL' ? status !== 'DONE' : status === tab)

/**
 * 受取日が今日・過ぎたものの印。渡し終えた「未払い」と「完了」には付けない。
 * [today] は日本時間の今日（例: 2026-12-10）。
 */
export function dueLabel(item: Pick<Inquiry, 'status' | 'pickupDate'>, today: string): '期限切れ' | '今日' | null {
  if (item.status === 'UNPAID' || item.status === 'DONE' || !item.pickupDate || item.pickupDate > today) return null
  return item.pickupDate < today ? '期限切れ' : '今日'
}

const RANK: Record<InquiryStatus, number> = { ACCEPTED: 1, ON_HOLD: 1, CONSULTING: 2, UNPAID: 3, DONE: 4 }

/**
 * 期限切れと今日 → 保留と受付中 → 相談中 → 未払い → 完了。
 * まとまりの中は受取日が近い順で、未記入は一番上。同じなら、元の順（受けた日時の新しい順）のまま。
 */
export function sortForList<T extends Pick<Inquiry, 'status' | 'pickupDate'>>(items: T[], today: string): T[] {
  const rank = (item: T) => (dueLabel(item, today) ? 0 : (RANK[item.status] ?? 5))
  return [...items].sort((a, b) => rank(a) - rank(b) || (a.pickupDate ?? '').localeCompare(b.pickupDate ?? ''))
}
