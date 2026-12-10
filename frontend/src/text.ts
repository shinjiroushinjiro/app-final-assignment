// 画面に出す文字の整え。

/** 全角で打った数字とハイフンを、半角に直す（かな入力のまま打てるように）。 */
export function toHalfWidth(text: string): string {
  return text.normalize('NFKC').replace(/[‐‑‒–—―−ー]/g, '-')
}

/** 今日の日付（日本時間。例: 2026-12-10）。見る人の PC の時計の地域に左右されない。 */
export function todayInJapan(now: Date = new Date()): string {
  return new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Tokyo' }).format(now)
}

/**
 * 受付中にするのに、まだ要る項目の名前。裏側の判定（InquiryChange.status）と同じ 5 つ。
 * 段階 3 で条件を足す時は、両方を直す。
 */
export function missingFields(values: {
  name?: string | null
  requestDetail?: string | null
  budget?: string | null
  pickupDate?: string | null
  pickupTime?: string | null
}): string[] {
  const required = [
    [values.name, 'お名前'],
    [values.requestDetail, '用件'],
    [values.budget, '予算'],
    [values.pickupDate, '受取日'],
    [values.pickupTime, '受取の時刻'],
  ] as const
  return required.filter(([value]) => !value?.trim()).map(([, label]) => label)
}

/** 受取日時を一覧の形にする（例: 12/24 午前中）。年が違えば年も付ける。 */
export function formatPickup(date: string | null, time: string | null, thisYear: number = new Date().getFullYear()): string {
  const m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(date ?? '')
  const day = m ? `${Number(m[1]) === thisYear ? '' : `${m[1]}/`}${Number(m[2])}/${Number(m[3])}` : ''
  return [day, time ?? ''].filter(Boolean).join(' ') || '未記入'
}

/**
 * 受けた日時（日本時間。例: 2026-12-09T21:30:00）を、読みやすい形にする。
 * 時差の変換はしない（Date で読むと、見る人の PC の時計に左右されるため。文字のまま切り出す）。
 * 今年でなければ、年も付ける。形が違う時は、元の文字のまま返す。
 */
export function formatReceived(iso: string, thisYear: number = new Date().getFullYear()): string {
  const m = /^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})/.exec(iso)
  if (!m) return iso
  const [, year, month, day, hour, minute] = m
  const date = `${Number(month)}月${Number(day)}日`
  return `${Number(year) === thisYear ? '' : `${year}年`}${date} ${hour}:${minute}`
}
