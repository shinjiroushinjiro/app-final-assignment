import { afterEach, describe, expect, it, vi } from 'vitest'
import {
  ApiError, fetchInquiries, MESSAGE_FAILED, MESSAGE_UNCERTAIN, MESSAGE_UNREACHABLE, registerInquiry, UncertainError,
} from './api'

const json = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })

const saved = { id: 1, customerName: null, phone: '09000000000', status: 'ON_HOLD', receivedAt: '2026-12-09T21:30:00' }

afterEach(() => vi.unstubAllGlobals())

describe('一覧を読む', () => {
  it('配列を返す。待つ時間に上限をつけて呼ぶ', async () => {
    const fetchMock = vi.fn().mockResolvedValue(json([saved]))
    vi.stubGlobal('fetch', fetchMock)
    expect(await fetchInquiries()).toEqual([saved])
    const [path, init] = fetchMock.mock.calls[0] as [string, RequestInit]
    expect(path).toBe('/api/inquiries')
    expect(init.method).toBe('GET')
    expect(init.signal).toBeInstanceOf(AbortSignal)
  })

  it('配列でない返事は、失敗にする', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(json({ no: 'list' })))
    await expect(fetchInquiries()).rejects.toThrow(MESSAGE_FAILED)
  })
})

describe('登録する', () => {
  it('JSON で送り、保存された 1 件を返す', async () => {
    const fetchMock = vi.fn().mockResolvedValue(json(saved, 201))
    vi.stubGlobal('fetch', fetchMock)
    expect(await registerInquiry({ name: '', phone: '09000000000' })).toEqual(saved)
    const [path, init] = fetchMock.mock.calls[0] as [string, RequestInit]
    expect(path).toBe('/api/inquiries')
    expect(init.method).toBe('POST')
    expect((init.headers as Record<string, string>)['Content-Type']).toBe('application/json')
    expect(JSON.parse(init.body as string)).toEqual({ name: '', phone: '09000000000' })
    expect(init.signal).toBeInstanceOf(AbortSignal)
  })

  it('裏側が「入力が正しくない」（400）と言ったら、その短い文を使う', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(json({ message: '電話番号を入力してください' }, 400)))
    await expect(registerInquiry({ name: '', phone: '' })).rejects.toThrow('電話番号を入力してください')
  })

  it('DB が使えない（503）の時も、裏側の短い文を使う', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(json({ message: 'いま保存できません。しばらくしてから、もう一度お試しください' }, 503)))
    await expect(registerInquiry({ name: '', phone: '09000000000' })).rejects.toThrow('いま保存できません')
  })

  it('400 でも、文が無い・長すぎる・文字でない時は、決まった文にする', async () => {
    for (const body of [{}, { message: 'あ'.repeat(201) }, { message: 123 }, { message: '' }]) {
      vi.stubGlobal('fetch', vi.fn().mockResolvedValue(json(body, 400)))
      await expect(registerInquiry({ name: '', phone: '1' })).rejects.toThrow(MESSAGE_FAILED)
    }
  })

  it('400 の返事が JSON でなくても、決まった文にする（内部の情報を出さない）', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response('<html>secret stack trace</html>', { status: 400 })))
    const error = await registerInquiry({ name: '', phone: '1' }).catch((e: unknown) => e)
    expect(error).toBeInstanceOf(ApiError)
    expect((error as Error).message).toBe(MESSAGE_FAILED)
  })

  it('400・503 以外（403・500 など）は、本文を使わず、決まった文にする', async () => {
    for (const status of [403, 404, 415, 500]) {
      vi.stubGlobal('fetch', vi.fn().mockResolvedValue(json({ message: 'secret detail' }, status)))
      const error = await registerInquiry({ name: '', phone: '09000000000' }).catch((e: unknown) => e)
      expect((error as Error).message).toBe(MESSAGE_FAILED)
      expect((error as Error).message).not.toContain('secret')
    }
  })

  it('返事が来なかった（打ち切り・通信切れ）時は、保存できたか分からないと言う。内部の情報を出さない', async () => {
    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new Error('boom: internal')))
    const error = await registerInquiry({ name: '', phone: '09000000000' }).catch((e: unknown) => e)
    expect(error).toBeInstanceOf(UncertainError)
    expect((error as Error).message).toBe(MESSAGE_UNCERTAIN)
    expect((error as Error).message).not.toContain('boom')
  })

  it('一覧を読む時の通信切れは、「つながりません」のまま（保存の話ではない）', async () => {
    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new Error('boom')))
    const error = await fetchInquiries().catch((e: unknown) => e)
    expect(error).not.toBeInstanceOf(UncertainError)
    expect((error as Error).message).toBe(MESSAGE_UNREACHABLE)
    expect(MESSAGE_UNREACHABLE).toBe('つながりません。電話の内容は、紙にメモしてください。')
  })
})
