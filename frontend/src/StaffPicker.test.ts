// @vitest-environment jsdom
import { afterEach, describe, expect, it, vi } from 'vitest'
import type { Staff } from './api'
import InquiryForm from './InquiryForm.vue'
import StaffPicker from './StaffPicker.vue'
import { mount, pick, press, type } from './testing'

const json = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })

/** 裏側のまね。名前の一覧を持ち、送られた依頼を残す。 */
function server() {
  const s = {
    list: [{ id: 1, name: '花村', manager: true }, { id: 2, name: '森', manager: false }] as Staff[],
    fail: null as Response | 'down' | null,
    hold: null as Promise<void> | null,
    sent: [] as string[],
  }
  vi.stubGlobal('fetch', vi.fn(async (path: string, init: RequestInit) => {
    if (init.method === 'GET') return json(s.list)
    s.sent.push(`${init.method} ${path} ${String(init.body ?? '')}`.trim())
    await s.hold
    if (s.fail === 'down') throw new Error('down')
    if (s.fail) return s.fail
    const name = init.body ? (JSON.parse(String(init.body)) as { name: string }).name : ''
    const id = Number(path.split('/').pop())
    if (init.method === 'POST') s.list = [...s.list, { id: s.list.length + 10, name, manager: false }]
    if (init.method === 'PUT') s.list = s.list.map((x) => (x.id === id ? { ...x, name } : x))
    if (init.method === 'DELETE') s.list = s.list.filter((x) => x.id !== id)
    return json(s.list)
  }))
  return s
}

let view: ReturnType<typeof mount>
let selected: (Staff | null)[] = []

afterEach(() => {
  view.unmount()
  vi.unstubAllGlobals()
  vi.restoreAllMocks()
})

const text = () => view.element.textContent ?? ''
const sees = (words: string) => vi.waitFor(() => expect(text()).toContain(words))
const select = () => pick<HTMLSelectElement>(view.element, 'select')
const button = (label: string) => pick<HTMLButtonElement>(view.element, `[aria-label="${label}"]`)
const input = (name: string) => pick<HTMLInputElement>(view.element, `input[name="${name}"]`)
const submit = (name: string) =>
  input(name).closest('form')!.dispatchEvent(new Event('submit', { cancelable: true }))
const current = () => selected.at(-1)?.name

async function show() {
  selected = []
  const s = server()
  view = mount(StaffPicker, { onSelect: (staff: Staff | null) => selected.push(staff) })
  await vi.waitFor(() => expect(current()).toBe('花村'))
  return s
}

async function manage() {
  const s = await show()
  pick<HTMLButtonElement>(view.element, '[data-testid="manage-staff"]').click()
  await vi.waitFor(() => input('new-staff'))
  return s
}

function choose(id: string) {
  select().value = id
  select().dispatchEvent(new Event('change'))
}

describe('使う人', () => {
  it('最初は店長。選び直せる', async () => {
    await show()
    expect(text()).toContain('花村（店長）')
    choose('2')
    await vi.waitFor(() => expect(current()).toBe('森'))
  })

  it('足す・名前を変える。店長に削除のボタンは無い', async () => {
    const s = await manage()
    expect(view.element.querySelector('[aria-label="花村を削除"]')).toBeNull()
    type(input('new-staff'), '海野')
    submit('new-staff')
    await sees('海野')
    await vi.waitFor(() => expect(input('new-staff').value).toBe(''))
    button('森の名前を編集').click()
    await vi.waitFor(() => expect(input('rename').value).toBe('森'))
    type(input('rename'), '林')
    submit('rename')
    await sees('林')
    expect(view.element.querySelector('input[name="rename"]')).toBeNull()
    expect(s.sent).toEqual(['POST /api/staff {"name":"海野"}', 'PUT /api/staff/2 {"name":"林"}'])
  })

  it('削除は確かめてから。選んでいた人を消すと、店長に戻る', async () => {
    const s = await manage()
    choose('2')
    const ask = vi.spyOn(window, 'confirm').mockReturnValue(false)
    button('森を削除').click()
    expect(ask.mock.calls[0][0]).toContain('前の記録の「受けた人」は残ります')
    expect(s.sent).toEqual([])
    ask.mockReturnValue(true)
    button('森を削除').click()
    await vi.waitFor(() => expect(text()).not.toContain('森'))
    expect(current()).toBe('花村')
  })

  it('5 人になると、足す欄を出さない', async () => {
    const s = await show()
    s.list = [1, 2, 3, 4, 5].map((id) => ({ id, name: `名${id}`, manager: id === 1 }))
    pick<HTMLButtonElement>(view.element, '[data-testid="manage-staff"]').click()
    await sees('5 人までです')
    expect(view.element.querySelector('input[name="new-staff"]')).toBeNull()
  })

  it('断られたら理由を出して、打った文字を残す。続けて、ほかの操作ができる', async () => {
    const s = await manage()
    s.fail = json({ message: '同じ名前があります' }, 400)
    type(input('new-staff'), '森')
    submit('new-staff')
    await sees('同じ名前があります')
    expect(input('new-staff').value).toBe('森')
    s.fail = null
    button('森の名前を編集').click()
    await vi.waitFor(() => input('rename'))
    s.fail = 'down'
    submit('rename')
    await sees('できたか分かりません')
    s.fail = null
    submit('rename')
    await vi.waitFor(() => expect(view.element.querySelector('input[name="rename"]')).toBeNull())
  })

  it('返事が遅い間は二重に送らず、打ち足した文字を消さない', async () => {
    const s = await manage()
    let release = () => {}
    s.hold = new Promise<void>((resolve) => { release = resolve })
    type(input('new-staff'), '海野')
    submit('new-staff')
    submit('new-staff')
    await vi.waitFor(() => expect(button('森を削除').disabled).toBe(true))
    type(input('new-staff'), '次の人')
    release()
    await sees('海野')
    expect(s.sent).toHaveLength(1)
    expect(input('new-staff').value).toBe('次の人')
  })

  it('変換中の Esc では閉じない。Esc で閉じて、ボタンに戻る', async () => {
    await manage()
    press(input('new-staff'), 'Escape', true)
    expect(view.element.querySelector('.panel')).not.toBeNull()
    press(input('new-staff'), 'Escape')
    await vi.waitFor(() => expect(view.element.querySelector('.panel')).toBeNull())
    expect(document.activeElement?.getAttribute('data-testid')).toBe('manage-staff')
  })
})

describe('登録の欄の「受けた人」', () => {
  it('名前を出して、番号を送る', async () => {
    const fetchMock = vi.fn().mockResolvedValue(json({ id: 1 }, 201))
    vi.stubGlobal('fetch', fetchMock)
    view = mount(InquiryForm, { receiver: { id: 2, name: '森', manager: false } })
    expect(pick(view.element, '[data-testid="receiver"]').textContent).toContain('受けた人: 森')
    type(input('phone'), '000-0000-0000')
    submit('phone')
    await vi.waitFor(() => expect(fetchMock).toHaveBeenCalled())
    expect(JSON.parse(String(fetchMock.mock.calls[0][1].body))).toMatchObject({ staffId: 2 })
  })

  it('名前を読み込めない時は、記録されないと出す（登録はできる）', () => {
    view = mount(InquiryForm, { receiver: null })
    expect(text()).toContain('記録されません')
  })
})
