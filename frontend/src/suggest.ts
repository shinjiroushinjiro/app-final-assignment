// 過去の名前・電話番号の呼び出し（F-12）。今の一覧の中から探すだけで、裏側には送らず、ブラウザーにも保存しない。
import { toHalfWidth } from './text'

/** ほかのお客様の情報を出しすぎないための決まり（打った量が足りないうちは出さない）。 */
export const NAME_MIN = 2
export const DIGITS_MIN = 4
export const SUGGEST_MAX = 3

export type Contact = { name: string | null; phone: string }

const digitsOf = (phone: string) => toHalfWidth(phone).replace(/[^0-9]/g, '')
const plain = (name: string) => name.normalize('NFKC').replace(/\s/g, '')

/**
 * 打っている欄（名前か電話番号）に合う、過去の人を新しい順に返す。
 * 同じ人（名前と番号の数字が同じ）は 1 回だけ。今の欄と同じ内容は出さない。ハイフンの有無は無視する。
 */
export function suggest(
  history: { customerName: string | null; phone: string }[],
  field: 'name' | 'phone',
  current: { name: string; phone: string },
): Contact[] {
  const word = field === 'name' ? plain(current.name) : digitsOf(current.phone)
  if ([...word].length < (field === 'name' ? NAME_MIN : DIGITS_MIN)) return []

  const keyOf = (name: string, phone: string) => `${plain(name)}/${digitsOf(phone)}`
  const seen = new Set([keyOf(current.name, current.phone)])
  const found: Contact[] = []
  for (const item of history) {
    const hit = field === 'name' ? plain(item.customerName ?? '').includes(word) : digitsOf(item.phone).includes(word)
    const key = keyOf(item.customerName ?? '', item.phone)
    if (!hit || seen.has(key)) continue
    seen.add(key)
    found.push({ name: item.customerName, phone: item.phone })
    if (found.length === SUGGEST_MAX) break
  }
  return found
}
