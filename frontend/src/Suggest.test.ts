import { afterEach, describe, expect, it, vi } from 'vitest'
import InquiryForm from './InquiryForm.vue'
import { suggest } from './suggest'
import { mount, pick, type } from './testing'

// 新しい順（一覧と同じ）。番号は架空
const history = [
  { customerName: '花村 一', phone: '000-1111-2222' },
  { customerName: '花村一', phone: '00011112222' }, // 同じ人（空白とハイフンの違い）
  { customerName: null, phone: '000-1111-3333' },
  { customerName: '花村二', phone: '000-4444-5555' },
  { customerName: '花村三', phone: '000-6666-7777' },
  { customerName: '花村四', phone: '000-8888-9999' },
]
const byName = (name: string) => suggest(history, 'name', { name, phone: '' }).map((c) => c.name)
const byPhone = (phone: string) => suggest(history, 'phone', { name: '', phone }).map((c) => c.phone)

describe('過去の名前・電話番号の呼び出し', () => {
  it('打った量が足りないうちは出さない（名前は 2 文字、番号は数字 4 けたから）', () => {
    expect(byName('花')).toEqual([])
    expect(byPhone('000-')).toEqual([])
  })

  it('新しい順に 3 件まで。同じ人は 1 回。ハイフンと全角は無視して探す', () => {
    expect(byName('花村')).toEqual(['花村 一', '花村二', '花村三'])
    expect(byPhone('１１１１')).toEqual(['000-1111-2222', '000-1111-3333'])
  })

  it('今の欄と同じ内容は、出さない', () => {
    expect(suggest(history, 'phone', { name: '花村一', phone: '00011112222' })).toEqual([])
  })
})

let current: { unmount: () => void } | undefined
afterEach(() => {
  current?.unmount()
  current = undefined
  vi.unstubAllGlobals()
  document.body.innerHTML = ''
})

describe('登録の欄: 候補', () => {
  it('候補を押すと名前と電話番号が入り、次の欄へ移る。押しただけでは登録しない', async () => {
    const fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
    const view = mount(InquiryForm, { history })
    current = view
    const name = pick<HTMLInputElement>(view.element, 'input[name="name"]')
    const phone = pick<HTMLInputElement>(view.element, 'input[name="phone"]')
    type(phone, '4444')
    await vi.waitFor(() => pick(view.element, '[data-testid="candidate"]'))
    pick<HTMLButtonElement>(view.element, '[data-testid="candidate"]').click()
    await vi.waitFor(() => expect(document.activeElement?.getAttribute('name')).toBe('requestDetail'))
    expect([name.value, phone.value]).toEqual(['花村二', '000-4444-5555'])
    expect(view.element.querySelector('[data-testid="candidate"]')).toBeNull()
    expect(fetchMock).not.toHaveBeenCalled()
  })

  it('11 文字以上の名前の記録を選んだ時は、番号だけ入れる（そのままでは登録できないため）', async () => {
    const view = mount(InquiryForm, { history: [{ customerName: '架空の長いお客様の名前', phone: '000-2222-3333' }] })
    current = view
    const name = pick<HTMLInputElement>(view.element, 'input[name="name"]')
    const phone = pick<HTMLInputElement>(view.element, 'input[name="phone"]')
    type(phone, '2222')
    await vi.waitFor(() => pick(view.element, '[data-testid="candidate"]'))
    pick<HTMLButtonElement>(view.element, '[data-testid="candidate"]').click()
    await vi.waitFor(() => expect([name.value, phone.value]).toEqual(['', '000-2222-3333']))
  })

  it('名前の無い記録を選んだ時は、打った名前を残す', async () => {
    const view = mount(InquiryForm, { history })
    current = view
    const name = pick<HTMLInputElement>(view.element, 'input[name="name"]')
    type(name, 'あ')
    type(pick<HTMLInputElement>(view.element, 'input[name="phone"]'), '3333')
    await vi.waitFor(() => pick(view.element, '[data-testid="candidate"]'))
    pick<HTMLButtonElement>(view.element, '[data-testid="candidate"]').click()
    expect(name.value).toBe('あ')
  })
})
