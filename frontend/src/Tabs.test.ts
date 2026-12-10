import { afterEach, describe, expect, it, vi } from 'vitest'
import App from './App.vue'
import { dueLabel, sortForList } from './order'
import { mount, pick, type } from './testing'

const record = (id: number, over: Record<string, unknown> = {}) => ({
  id, customerName: `客${id}`, phone: '09000000000', status: 'ON_HOLD', receivedAt: '2026-12-09T21:30:00',
  requestDetail: null, budget: null, pickupDate: null, pickupTime: null, version: 1,
  receiveWay: null, postalCode: null, prefecture: null, city: null, building: null, paymentMethod: null, paid: false,
  cardMessage: null, noCard: true, consulting: false, callRequested: false, callMemo: null, memo: null, ...over,
}) as never

const json = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })

let current: { unmount: () => void } | undefined
afterEach(() => {
  current?.unmount()
  current = undefined
  vi.unstubAllGlobals()
  document.body.innerHTML = ''
})

async function open(items: unknown[], ...replies: Response[]) {
  const fetchMock = vi.fn().mockResolvedValueOnce(json(items))
  for (const reply of replies) fetchMock.mockResolvedValueOnce(reply)
  vi.stubGlobal('fetch', fetchMock)
  const view = mount(App)
  current = view
  const element = view.element
  await vi.waitFor(() => expect(element.textContent).not.toContain('読み込んでいます'))
  const names = () => [...element.querySelectorAll('[data-testid="name"]')].map((e) => e.textContent)
  const get = <T extends Element = HTMLButtonElement>(selector: string) => pick<T>(element, selector)
  const tab = (key: string) => get(`[data-tab="${key}"]`)
  return { element, names, get, tab }
}

describe('並べ方', () => {
  const today = '2026-12-10'
  const item = (name: string, status: string, pickupDate: string | null) => ({ name, status, pickupDate }) as never

  it('期限切れと今日 → 保留と受付中 → 相談中 → 未払い → 完了。中は受取日が近い順で、未記入は上', () => {
    const items = [
      item('完了', 'DONE', '2026-12-01'), item('未払い', 'UNPAID', '2026-12-01'), item('相談', 'CONSULTING', null),
      item('先の受付', 'ACCEPTED', '2026-12-24'), item('明日の保留', 'ON_HOLD', '2026-12-11'),
      item('未記入', 'ON_HOLD', null), item('今日の相談', 'CONSULTING', today), item('過ぎた受付', 'ACCEPTED', '2026-12-09'),
    ]
    expect(sortForList(items, today).map((i) => (i as { name: string }).name))
      .toEqual(['過ぎた受付', '今日の相談', '未記入', '明日の保留', '先の受付', '相談', '未払い', '完了'])
  })

  it('「期限切れ」「今日」は、保留・受付中・相談中だけ', () => {
    for (const status of ['ON_HOLD', 'ACCEPTED', 'CONSULTING']) {
      expect(dueLabel(item('', status, '2026-12-09'), today)).toBe('期限切れ')
      expect(dueLabel(item('', status, today), today)).toBe('今日')
      expect(dueLabel(item('', status, '2026-12-11'), today)).toBeNull()
    }
    expect(dueLabel(item('', 'UNPAID', '2026-12-09'), today)).toBeNull()
    expect(dueLabel(item('', 'DONE', today), today)).toBeNull()
  })
})

describe('画面: タブ', () => {
  const items = [
    record(1, { status: 'ACCEPTED', pickupDate: '2000-01-01' }),
    record(2),
    record(3, { status: 'CONSULTING', consulting: true }),
    record(4, { status: 'DONE' }),
  ]

  it('件数が出て、タブで絞れる。「すべて」の完了は下にたたむ。期限切れの行は赤枠の印を付け、言葉は読み上げに残す', async () => {
    const v = await open(items)
    expect(v.tab('ALL').textContent).toContain('すべて（3）')
    expect(v.tab('DONE').textContent).toContain('完了（1）')
    expect(v.names()).toEqual(['客1', '客2', '客3'])
    expect(v.get('[data-testid="due"]').textContent).toBe('期限切れ')
    expect(v.get('[data-testid="due"]').classList.contains('sr-only')).toBe(true)
    expect(v.get('[data-testid="row"]').classList.contains('late')).toBe(true)
    expect(v.get('[data-testid="row"]').classList.contains('today')).toBe(false)
    v.get('[data-testid="done-fold"]').click()
    await vi.waitFor(() => expect(v.names()).toEqual(['客1', '客2', '客3', '客4']))
    v.tab('CONSULTING').click()
    await vi.waitFor(() => expect(v.names()).toEqual(['客3']))
    expect(v.tab('CONSULTING').getAttribute('aria-pressed')).toBe('true')
    v.tab('UNPAID').click()
    await vi.waitFor(() => expect(v.get('[data-testid="empty-tab"]').textContent).toContain('ありません'))
  })

  it('配達は「受け取り」に赤い線を引く。来店には引かない', async () => {
    const v = await open([record(1, { receiveWay: 'DELIVERY' }), record(2, { receiveWay: 'VISIT' })])
    const marked = [...v.element.querySelectorAll('[data-head="受け取り"] .mark')].map((e) => e.textContent?.trim())
    expect(marked).toEqual(['配達'])
  })

  it('保存して今の一覧から消える時は、タブを変えずに、移った先を知らせる', async () => {
    const v = await open([record(2)], json(record(2, { status: 'ACCEPTED', version: 2 })))
    v.tab('ON_HOLD').click()
    await vi.waitFor(() => expect(v.tab('ON_HOLD').getAttribute('aria-pressed')).toBe('true'))
    v.get('[data-testid="row"]').click()
    await vi.waitFor(() => v.get('[data-testid="edit"]'))
    v.get('[data-testid="edit"]').click()
    await vi.waitFor(() => v.get('form'))
    v.get('[data-testid="submit"]').click()
    await vi.waitFor(() => expect(v.get('[data-testid="notice"]').textContent).toContain('「受付中」に移りました'))
    expect(v.names()).toEqual([])
    expect(v.tab('ON_HOLD').getAttribute('aria-pressed')).toBe('true')
    await vi.waitFor(() => expect(document.activeElement).toBe(v.tab('ON_HOLD')))
    // タブを切り替えたら、知らせは消える
    v.tab('ACCEPTED').click()
    await vi.waitFor(() => expect(v.element.querySelector('[data-testid="notice"]')).toBeNull())
  })

  it('登録した記録が今の一覧に出ない時も、どこにあるかを知らせる', async () => {
    const v = await open([], json(record(9)))
    v.tab('ACCEPTED').click()
    v.get('[data-testid="open-form"]').click()
    await vi.waitFor(() => v.get('form'))
    type(v.get<HTMLInputElement>('input[name="phone"]'), '09000000000')
    v.get('[data-testid="submit"]').click()
    await vi.waitFor(() => expect(v.get('[data-testid="notice"]').textContent).toContain('「保留」にあります'))
  })
})
