// 裏側（/api/inquiries）との通信。画面の部品は、fetch を直接使わず、ここを通す。
// 失敗の時は、内部の情報（例外の名前・返事の本文そのもの）を画面に出さず、短い日本語の文だけを使う。

export type InquiryStatus = 'ON_HOLD' | 'CONSULTING' | 'ACCEPTED' | 'DONE'

export interface Inquiry {
  id: number
  customerName: string | null
  phone: string
  status: InquiryStatus
  /** 日本時間の日時。例: 2026-12-09T21:30:00（時差の印は付かない） */
  receivedAt: string
}

/** 画面にそのまま出してよい、短い日本語の文を持つ失敗。 */
export class ApiError extends Error {}

/**
 * 登録の返事が来なかった（打ち切り・通信切れ）。裏側は保存したかもしれない。
 * 押し直すと二重になるので、画面は「一覧を確かめてください」と案内する。
 */
export class UncertainError extends ApiError {}

const TIMEOUT_MS = 5000
export const MESSAGE_UNCERTAIN = '保存できたか分かりません。下の一覧を確かめてください。念のため紙にもメモしてください。'
export const MESSAGE_UNREACHABLE = 'つながりません。裏側が起動しているか、確かめてください。'
export const MESSAGE_FAILED = 'うまくいきませんでした。もう一度お試しください。'
const MESSAGE_MAX = 200

/** 裏側の返事の { message } を、短い文字なら取り出す（400・503 の時だけ使う）。 */
async function messageFrom(response: Response): Promise<string | null> {
  try {
    const body: unknown = await response.json()
    if (typeof body === 'object' && body !== null && 'message' in body) {
      const message = (body as { message: unknown }).message
      if (typeof message === 'string' && message.length > 0 && message.length <= MESSAGE_MAX) return message
    }
  } catch {
    // 読めない返事は、使わない
  }
  return null
}

async function call(path: string, init: RequestInit): Promise<Response> {
  let response: Response
  try {
    // 裏側が応答しない時は、5 秒で打ち切る（待ち続けないように）
    response = await fetch(path, { ...init, signal: AbortSignal.timeout(TIMEOUT_MS) })
  } catch {
    // 書き込みは、送った後で切れた可能性がある（保存されたか分からない）。読む操作は、そうではない
    throw init.method === 'POST' ? new UncertainError(MESSAGE_UNCERTAIN) : new ApiError(MESSAGE_UNREACHABLE)
  }
  if (response.ok) return response
  const detail = response.status === 400 || response.status === 503 ? await messageFrom(response) : null
  throw new ApiError(detail ?? MESSAGE_FAILED)
}

/** 一覧を読む（新しい順。裏側が 1,000 件までに絞る）。 */
export async function fetchInquiries(): Promise<Inquiry[]> {
  const response = await call('/api/inquiries', { method: 'GET' })
  const body: unknown = await response.json().catch(() => null)
  if (!Array.isArray(body)) throw new ApiError(MESSAGE_FAILED)
  return body as Inquiry[]
}

/** 登録する。名前は空でもよい。電話番号の形は、裏側が確かめる（決まりを 2 か所に持たない）。 */
export async function registerInquiry(input: { name: string; phone: string }): Promise<Inquiry> {
  const response = await call('/api/inquiries', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ name: input.name, phone: input.phone }),
  })
  const body: unknown = await response.json().catch(() => null)
  if (typeof body !== 'object' || body === null) throw new ApiError(MESSAGE_FAILED)
  return body as Inquiry
}
