// 裏側（/api/inquiries）との通信。画面の部品は、fetch を直接使わず、ここを通す。
// 失敗の時は、内部の情報（例外の名前・返事の本文そのもの）を画面に出さず、短い日本語の文だけを使う。

export type InquiryStatus = 'ON_HOLD' | 'CONSULTING' | 'ACCEPTED' | 'UNPAID' | 'DONE'

export interface Inquiry {
  id: number
  customerName: string | null
  phone: string
  status: InquiryStatus
  /** 日本時間の日時。例: 2026-12-09T21:30:00（時差の印は付かない） */
  receivedAt: string
  requestDetail: string | null
  budget: string | null
  /** 例: 2026-12-24 */
  pickupDate: string | null
  /** 「午前中」などの時間帯か、「17:00」 */
  pickupTime: string | null
  /** 何回目の内容か。書き足す時に送り返す（古い画面からの保存を、裏側が断る） */
  version: number
  receiveWay: 'VISIT' | 'DELIVERY' | null
  postalCode: string | null
  prefecture: string | null
  city: string | null
  building: string | null
  paymentMethod: 'CASH' | 'QR' | 'TRANSFER' | null
  paid: boolean
  cardMessage: string | null
  noCard: boolean
  /** 受けた人（受けた時の名前）。前の記録は空 */
  receivedBy?: string | null
  /** 相談（する と相談中） */
  consulting: boolean
  /** こちらから電話する（する と保留を優先） */
  callRequested: boolean
  callMemo: string | null
  memo: string | null
  /** 取りやめて完了にした */
  cancelled: boolean
}

/** 使う人。 */
export interface Staff {
  id: number
  name: string
  manager: boolean
}

/** 書き足しで送る内容。記録を丸ごと送る（空の欄は、空になる）。 */
export interface InquiryInput {
  name: string
  phone: string
  requestDetail: string
  budget: string
  pickupDate: string
  pickupTime: string
  receiveWay: string
  postalCode: string
  prefecture: string
  city: string
  building: string
  paymentMethod: string
  paid: boolean
  /** 空は「カードなし」 */
  cardMessage: string
  consulting: boolean
  callRequested: boolean
  /** 「電話しない」でも残す */
  callMemo: string
  memo: string
  /** 例: 2026-12-10T09:30。直した時だけ送る */
  receivedAt?: string
}

/** 何も打っていない登録の欄。 */
export const blankInput = (): InquiryInput => ({
  name: '', phone: '', requestDetail: '', budget: '', pickupDate: '', pickupTime: '', receiveWay: '',
  postalCode: '', prefecture: '', city: '', building: '', paymentMethod: '', paid: false, cardMessage: '',
  consulting: false, callRequested: false, callMemo: '', memo: '',
})

/** 画面にそのまま出してよい、短い日本語の文を持つ失敗。 */
export class ApiError extends Error {}

/**
 * 登録の返事が来なかった（打ち切り・通信切れ）。裏側は保存したかもしれない。
 * 押し直すと二重になるので、画面は「一覧を確かめてください」と案内する。
 */
export class UncertainError extends ApiError {}

/** 書き足しを断られた: 画面の内容が古い（409）か、記録が無い（404）。 */
export class StaleError extends ApiError {}
export class GoneError extends ApiError {}

const TIMEOUT_MS = 5000
export const MESSAGE_UNCERTAIN = '保存できたか分かりません。下の一覧を確かめてください。念のため紙にもメモしてください。'
export const MESSAGE_UNREACHABLE = 'つながりません。電話の内容は、紙にメモしてください。'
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

export const MESSAGE_EXPIRED = 'ログインが切れました。入り直してから、もう一度押してください。'

let sessionExpired: () => void = () => {}

/** ログインが切れた返事（401）が来た時に呼ぶものを決める。 */
export function onSessionExpired(handler: () => void) {
  sessionExpired = handler
}

/** 書き込みには、裏側がクッキーで渡した合言葉（CSRF 対策）を、見出しに付けて返す。 */
function withToken(init: RequestInit): RequestInit {
  if (init.method === 'GET') return init
  const token = document.cookie.split('; ').find((part) => part.startsWith('XSRF-TOKEN='))?.slice('XSRF-TOKEN='.length)
  if (!token) return init
  return { ...init, headers: { ...(init.headers as Record<string, string>), 'X-XSRF-TOKEN': decodeURIComponent(token) } }
}

async function send(path: string, init: RequestInit): Promise<Response> {
  // 裏側が応答しない時は、5 秒で打ち切る（待ち続けないように）
  return fetch(path, { ...withToken(init), signal: AbortSignal.timeout(TIMEOUT_MS) })
}

async function call(path: string, init: RequestInit): Promise<Response> {
  let response: Response
  try {
    response = await send(path, init)
  } catch {
    // 書き込みは、送った後で切れた可能性がある（保存されたか分からない）。読む操作は、そうではない
    throw init.method === 'GET' ? new ApiError(MESSAGE_UNREACHABLE) : new UncertainError(MESSAGE_UNCERTAIN)
  }
  if (response.ok) return response
  // 401 は、裏側が何もせずに断った返事（保存されていないことが分かる）
  if (response.status === 401) {
    sessionExpired()
    throw new ApiError(MESSAGE_EXPIRED)
  }
  // 409（古い内容）と 404（削除された）は、1 件の記録を書き換える返事だけで読む（登録では読まない）
  const update = path.startsWith('/api/inquiries/') && (response.status === 409 || response.status === 404)
  const detail = update || response.status === 400 || response.status === 503 ? await messageFrom(response) : null
  const message = detail ?? MESSAGE_FAILED
  if (update) throw response.status === 409 ? new StaleError(message) : new GoneError(message)
  throw new ApiError(message)
}

export type SessionState = 'SETUP' | 'LOGGED_OUT' | 'LOGGED_IN'

/** ログインの窓口の呼び出し。失敗の時は、画面に出せる短い文にする（401 は「パスワードが違う」）。 */
async function auth(path: string, init: RequestInit): Promise<Response> {
  let response: Response
  try {
    response = await send(path, init)
  } catch {
    throw new ApiError(MESSAGE_UNREACHABLE)
  }
  if (response.ok) return response
  const readable = [400, 401, 409, 503].includes(response.status)
  throw new ApiError((readable ? await messageFrom(response) : null) ?? MESSAGE_FAILED)
}

/** 今の状態を聞く。この返事で、合言葉のクッキーも受け取る。 */
export async function fetchSession(): Promise<SessionState> {
  const response = await auth('/api/session', { method: 'GET' })
  const body = (await response.json().catch(() => null)) as { state?: unknown } | null
  const state = body?.state
  if (state !== 'SETUP' && state !== 'LOGGED_OUT' && state !== 'LOGGED_IN') throw new ApiError(MESSAGE_FAILED)
  return state
}

const postAuth = async (path: string, payload: object) => {
  await auth(path, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(payload) })
}

export const setupPassword = (password: string, confirm: string) => postAuth('/api/setup', { password, confirm })
export const login = (password: string) => postAuth('/api/login', { password })
export const logout = () => postAuth('/api/logout', {})

/** 一覧を読む（新しい順。裏側が 1,000 件までに絞る）。 */
export async function fetchInquiries(): Promise<Inquiry[]> {
  const response = await call('/api/inquiries', { method: 'GET' })
  const body: unknown = await response.json().catch(() => null)
  if (!Array.isArray(body)) throw new ApiError(MESSAGE_FAILED)
  return body as Inquiry[]
}

/** 1 件の記録を書き換えて、書き換えた後の内容を受け取る。 */
async function write(path: string, method: 'PUT' | 'POST', payload: object): Promise<Inquiry> {
  const response = await call(path, {
    method,
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(payload),
  })
  const body: unknown = await response.json().catch(() => null)
  // 返事が読めない時は、保存されたかもしれない
  if (typeof body !== 'object' || body === null) throw new UncertainError(MESSAGE_UNCERTAIN)
  return body as Inquiry
}

/** 書き足しを保存する。決まりの確かめと、状態の判定は、裏側がする。 */
export const updateInquiry = (id: number, version: number, input: InquiryInput) =>
  write(`/api/inquiries/${id}`, 'PUT', { version, ...input })

export type StatusAction = 'complete' | 'reopen' | 'cancel'

/** 本当に消す（戻せない）。画面で見ていた版の番号を付ける（ほかで変わっていたら、断られる）。 */
export async function deleteInquiry(id: number, version: number): Promise<void> {
  await call(`/api/inquiries/${id}?version=${version}`, { method: 'DELETE' })
}

/** 完了にする（complete）、完了を取り消す（reopen）、注文を取りやめる（cancel）。 */
export const changeStatus = (id: number, version: number, action: StatusAction) =>
  write(`/api/inquiries/${id}/${action}`, 'POST', { version })

/** 使う人の一覧と、追加・改名・削除。書き換えは、変えた後の一覧を返す。 */
async function staff(path: string, method: 'GET' | 'POST' | 'PUT' | 'DELETE', payload?: object): Promise<Staff[]> {
  const response = await call(path, {
    method,
    ...(payload ? { headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(payload) } : {}),
  })
  const body: unknown = await response.json().catch(() => null)
  if (!Array.isArray(body)) throw new ApiError(MESSAGE_FAILED)
  return body as Staff[]
}

export const fetchStaff = () => staff('/api/staff', 'GET')
export const addStaff = (name: string) => staff('/api/staff', 'POST', { name })
export const renameStaff = (id: number, name: string) => staff(`/api/staff/${id}`, 'PUT', { name })
export const deleteStaff = (id: number) => staff(`/api/staff/${id}`, 'DELETE')

/** 登録する。名前は空でもよい。電話番号の形は、裏側が確かめる（決まりを 2 か所に持たない）。 */
export async function registerInquiry(
  input: Partial<InquiryInput> & Pick<InquiryInput, 'name' | 'phone'> & { staffId?: number },
): Promise<Inquiry> {
  const { name, phone, staffId, ...rest } = input
  // 打っていない欄は、送らない
  const filled = Object.fromEntries(Object.entries(rest).filter(([, value]) => Boolean(value)))
  const response = await call('/api/inquiries', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ name, phone, staffId, ...filled }),
  })
  const body: unknown = await response.json().catch(() => null)
  if (typeof body !== 'object' || body === null) throw new ApiError(MESSAGE_FAILED)
  return body as Inquiry
}
