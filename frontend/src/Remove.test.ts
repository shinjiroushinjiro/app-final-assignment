import { afterEach, describe, expect, it, vi } from 'vitest'
import App from './App.vue'
import { mount, pick, press, type } from './testing'

const record = (id: number, over: Record<string, unknown> = {}) => ({
  id, customerName: `客${id}`, phone: '09000000000', status: 'ON_HOLD', receivedAt: '2026-12-09T21:30:00',
  requestDetail: null, budget: null, pickupDate: null, pickupTime: null, version: 1,
  receiveWay: null, postalCode: null, prefecture: null, city: null, building: null, paymentMethod: null, paid: false,
  cardMessage: null, noCard: true, consulting: false, callRequested: false, callMemo: null, memo: null,
  cancelled: false, ...over,
})

const json = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })

let current: { unmount: () => void } | undefined
afterEach(() => {
  current?.unmount()
  current = undefined
  vi.unstubAllGlobals()
  document.body.innerHTML = ''
})

async function open(...replies: (Response | Promise<Response> | Error)[]) {
  const fetchMock = vi.fn()
  for (const reply of replies) {
    fetchMock.mockImplementationOnce(() => (reply instanceof Error ? Promise.reject(reply) : Promise.resolve(reply)))
  }
  vi.stubGlobal('fetch', fetchMock)
  const view = mount(App)
  current = view
  const element = view.element
  await vi.waitFor(() => pick(element, '[data-testid="updated"], [data-testid="list-error"]'))
  const names = () => [...element.querySelectorAll('[data-testid="name"]')].map((e) => e.textContent)
  const get = <T extends Element = HTMLButtonElement>(selector: string) => pick<T>(element, selector)
  const has = (selector: string) => element.querySelector(selector) !== null
  const click = (testid: string) => get(`[data-testid="${testid}"]`).click()
  const shown = (testid: string) => vi.waitFor(() => get(`[data-testid="${testid}"]`))
  const openRow = async () => {
    get('[data-testid="row"]').click()
    await shown('delete')
  }
  const comeBack = () => window.dispatchEvent(new Event('focus'))
  return { element, fetchMock, names, get, has, click, shown, openRow, comeBack }
}

describe('画面: 削除と取りやめ', () => {
  it('削除は確かめてから。「やめる」と Esc では消えず、「削除する」で版の番号を付けて呼ぶ', async () => {
    const v = await open(json([record(1, { version: 3 })]), new Response(null, { status: 204 }))
    await v.openRow()
    v.click('delete')
    await vi.waitFor(() => expect(document.activeElement).toBe(v.get('[data-testid="delete-no"]')))
    expect(v.element.textContent).toContain('客1（09000000000）を削除します')
    press(v.get('[data-testid="delete-no"]'), 'Escape')
    await vi.waitFor(() => expect(v.has('[data-testid="delete-yes"]')).toBe(false))
    expect(v.fetchMock).toHaveBeenCalledTimes(1)
    v.click('delete')
    await v.shown('delete-yes')
    v.click('delete-yes')
    await v.shown('empty')
    expect(v.fetchMock.mock.calls[1][0]).toBe('/api/inquiries/1?version=3')
    expect(v.fetchMock.mock.calls[1][1].method).toBe('DELETE')
    expect(v.get('[data-testid="notice"]').textContent).toContain('削除しました')
  })

  it('ほかで変わっていたら削除せず、知らせて読み直す', async () => {
    const v = await open(json([record(1)]), json({ message: 'ほかで変更されています' }, 409),
      json([record(1, { version: 2, customerName: '直した人' })]))
    await v.openRow()
    v.click('delete')
    await v.shown('delete-yes')
    v.click('delete-yes')
    await vi.waitFor(() => expect(v.names()).toEqual(['直した人']))
    expect(v.get('[data-testid="notice"]').textContent).toContain('削除していません')
  })

  it('取りやめると完了に移り、印が付く。完了と未払いには、取りやめのボタンを出さない', async () => {
    const done = record(1, { status: 'DONE', cancelled: true, version: 2 })
    const v = await open(json([record(1)]), json(done))
    await v.openRow()
    v.click('cancel-order')
    await v.shown('notice')
    expect(v.get('[data-testid="notice"]').textContent).toContain('「完了」に移りました')
    expect(v.fetchMock.mock.calls[1][0]).toBe('/api/inquiries/1/cancel')
    v.click('done-fold')
    await v.shown('cancelled')
    await v.shown('delete')
    expect(v.has('[data-testid="cancel-order"]')).toBe(false)
  })
})

describe('画面: スマホの幅は見るだけ', () => {
  // 幅の決まり（style.css）は jsdom では働かない。ここでは、変える操作に隠す印があることを確かめる
  it('開いた行と一覧の上の、変える操作には、全部に pc-only が付く', async () => {
    const v = await open(json([record(1), record(2, { status: 'ACCEPTED' }), record(3, { status: 'UNPAID' })]))
    for (const row of v.element.querySelectorAll<HTMLElement>('[data-testid="row"]')) {
      row.click()
      await v.shown('edit')
      const changing = [...v.element.querySelectorAll('[data-testid="detail"] button')]
      expect(changing.length).toBeGreaterThan(0)
      expect(changing.filter((button) => !button.closest('.pc-only'))).toEqual([])
    }
    expect(v.get('[data-testid="open-form"]').classList).toContain('pc-only')
    expect(v.get<HTMLElement>('[data-testid="view-only"]').classList).toContain('narrow-only')
  })
})

describe('画面: 戻った時の読み直し', () => {
  it('戻ると読み直して、時刻を出す。打ちかけの入力は消さない', async () => {
    const v = await open(json([record(1)]), json([record(1), record(2)]))
    v.click('open-form')
    await vi.waitFor(() => v.get('form'))
    type(v.get<HTMLInputElement>('input[name="name"]'), '打ちかけ')
    v.comeBack()
    await vi.waitFor(() => expect(v.names()).toEqual(['客1', '客2']))
    expect(v.get<HTMLInputElement>('input[name="name"]').value).toBe('打ちかけ')
    expect(v.get('[data-testid="updated"]').textContent).toMatch(/最終更新 \d{2}:\d{2}/)
  })

  it('読み直しに失敗しても、今の一覧は残して、そう知らせる', async () => {
    const v = await open(json([record(1)]), new TypeError('切れた'))
    v.comeBack()
    await vi.waitFor(() => expect(v.get('[data-testid="updated"]').textContent).toContain('読み込めませんでした'))
    expect(v.names()).toEqual(['客1'])
  })

  it('読み直しの返事を待つ間に削除したら、古い返事で行を戻さない', async () => {
    let reply: (response: Response) => void = () => {}
    const slow = new Promise<Response>((resolve) => { reply = resolve })
    const v = await open(json([record(1)]), slow, new Response(null, { status: 204 }))
    await v.openRow()
    v.comeBack()
    v.click('delete')
    await v.shown('delete-yes')
    v.click('delete-yes')
    await v.shown('empty')
    reply(json([record(1)]))
    await new Promise((resolve) => setTimeout(resolve, 0))
    expect(v.names()).toEqual([])
  })
})
