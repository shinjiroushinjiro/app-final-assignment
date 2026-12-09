// 画面に出す文字の整え。

/** 全角で打った数字とハイフンを、半角に直す（かな入力のまま打てるように）。 */
export function toHalfWidth(text: string): string {
  return text.normalize('NFKC').replace(/[‐‑‒–—―−ー]/g, '-')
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
