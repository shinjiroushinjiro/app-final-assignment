import { afterEach, describe, expect, it, vi } from 'vitest'
import App from './App.vue'
import { mount, pick, type } from './testing'

const json = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })
const item = (id: number, name: string | null, phone = '09000000000') =>
  ({ id, customerName: name, phone, status: 'ON_HOLD', receivedAt: '2026-12-09T21:30:00' })

let current: { unmount: () => void } | undefined
async function show(fetchMock: ReturnType<typeof vi.fn>) {
  vi.stubGlobal('fetch', fetchMock)
  const view = mount(App)
  current = view
  await vi.waitFor(() => expect(view.element.textContent).not.toContain('読み込んでいます'))
  return view
}
const rows = (root: HTMLElement) => [...root.querySelectorAll('[data-testid="row"]')]

afterEach(() => {
  current?.unmount()
  current = undefined
  vi.unstubAllGlobals()
  document.body.innerHTML = ''
})

describe('画面: 一覧', () => {
  it('裏側の一覧を、受け取った順（新しい順）に出す。状態は文字で示す', async () => {
    const { element } = await show(vi.fn().mockResolvedValue(json([item(2, '花子'), item(1, '太郎')])))
    const r = rows(element)
    expect(r).toHaveLength(2)
    expect(r[0].textContent).toContain('花子')
    expect(r[1].textContent).toContain('太郎')
    expect(r[0].textContent).toContain('保留')
    expect(pick(element, '[data-tab="ALL"]').textContent).toContain('（2）')
  })

  it('0 件の時は、次にすることを案内する', async () => {
    const { element } = await show(vi.fn().mockResolvedValue(json([])))
    expect(pick(element, '[data-testid="empty"]').textContent).toContain('＋ 登録')
  })

  it('名前が空の行は、薄い字で「（名前なし）」と出す', async () => {
    const { element } = await show(vi.fn().mockResolvedValue(json([item(1, null)])))
    expect(pick(element, '[data-testid="no-name"]').textContent).toBe('（名前なし）')
  })

  it('名前に HTML があっても、文字として表示する（動かさない）', async () => {
    const evil = '<img src=x onerror=alert(1)>'
    const { element } = await show(vi.fn().mockResolvedValue(json([item(1, evil)])))
    expect(element.querySelector('img')).toBeNull()
    expect(pick(element, '[data-testid="name"]').textContent).toBe(evil)
  })

  it('読めなかった時は、短い日本語の理由を出す。内部の情報は出さない', async () => {
    const { element } = await show(vi.fn().mockResolvedValue(json({ message: 'secret detail' }, 500)))
    const error = pick(element, '[data-testid="list-error"]')
    expect(error.textContent).toContain('うまくいきませんでした')
    expect(error.textContent).not.toContain('secret')
    expect(error.getAttribute('role')).toBe('alert')
  })

  it('読めなかった時と読み込み中は、「0 件」と見せない（0 件と取り違えない）', async () => {
    const { element } = await show(vi.fn().mockRejectedValue(new Error('boom')))
    expect(pick(element, '[data-tab="ALL"]').textContent).not.toContain('（')
  })

  it('通信が切れている時は、つながらないと出す', async () => {
    const { element } = await show(vi.fn().mockRejectedValue(new Error('boom')))
    expect(pick(element, '[data-testid="list-error"]').textContent).toContain('つながりません')
  })

  it('知らない状態が来ても、画面は壊れない', async () => {
    const odd = { ...item(1, '花子'), status: 'WEIRD' }
    const { element } = await show(vi.fn().mockResolvedValue(json([odd])))
    expect(rows(element)[0].textContent).toContain('WEIRD')
  })
})

describe('画面: 登録', () => {
  it('最初は入力欄が無く、「＋ 登録」で開く', async () => {
    const { element } = await show(vi.fn().mockResolvedValue(json([])))
    expect(element.querySelector('form')).toBeNull()
    pick<HTMLButtonElement>(element, '[data-testid="open-form"]').click()
    await vi.waitFor(() => pick(element, 'form'))
  })

  it('登録できたら、先頭に 1 件足して、入力欄を閉じる（一覧を読み直さない）', async () => {
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(json([item(1, '太郎')]))
      .mockResolvedValueOnce(json(item(2, '花子'), 201))
    const { element } = await show(fetchMock)
    pick<HTMLButtonElement>(element, '[data-testid="open-form"]').click()
    const phone = await vi.waitFor(() => pick<HTMLInputElement>(element, 'input[name="phone"]'))
    const name = pick<HTMLInputElement>(element, 'input[name="name"]')
    type(name, '花子')
    type(phone, '09000000000')
    pick<HTMLButtonElement>(element, '[data-testid="submit"]').click()
    await vi.waitFor(() => expect(rows(element)).toHaveLength(2))
    expect(rows(element)[0].textContent).toContain('花子')
    expect(element.querySelector('form')).toBeNull()
    expect(fetchMock).toHaveBeenCalledTimes(2)
  })

  it('返事が来なかった時は、入力欄を閉じ、一覧を読み直し、確かめるよう知らせる（二重登録を防ぐ）', async () => {
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(json([]))
      .mockRejectedValueOnce(new Error('timeout'))
      .mockResolvedValueOnce(json([item(1, '花子')])) // 実は保存されていた
    const { element } = await show(fetchMock)
    pick<HTMLButtonElement>(element, '[data-testid="open-form"]').click()
    const phone = await vi.waitFor(() => pick<HTMLInputElement>(element, 'input[name="phone"]'))
    type(phone, '09000000000')
    pick<HTMLButtonElement>(element, '[data-testid="submit"]').click()
    const notice = await vi.waitFor(() => pick<HTMLElement>(element, '[data-testid="notice"]'))
    expect(notice.textContent).toContain('保存できたか分かりません')
    expect(notice.textContent).toContain('念のため紙にもメモしてください')
    expect(notice.getAttribute('role')).toBe('status')
    expect(element.querySelector('form')).toBeNull()
    await vi.waitFor(() => expect(rows(element)).toHaveLength(1))
    expect(fetchMock).toHaveBeenCalledTimes(3)
  })

  it('次に登録の欄を開くと、前の知らせは消える', async () => {
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(json([]))
      .mockRejectedValueOnce(new Error('timeout'))
      .mockResolvedValueOnce(json([]))
    const { element } = await show(fetchMock)
    pick<HTMLButtonElement>(element, '[data-testid="open-form"]').click()
    const phone = await vi.waitFor(() => pick<HTMLInputElement>(element, 'input[name="phone"]'))
    type(phone, '09000000000')
    pick<HTMLButtonElement>(element, '[data-testid="submit"]').click()
    await vi.waitFor(() => pick(element, '[data-testid="notice"]'))
    pick<HTMLButtonElement>(element, '[data-testid="open-form"]').click()
    await vi.waitFor(() => expect(element.querySelector('[data-testid="notice"]')).toBeNull())
  })

  it('登録できた後と、やめた後は、カーソルが「＋ 登録」に戻る（続けて操作できる）', async () => {
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(json([]))
      .mockResolvedValueOnce(json(item(1, '花子'), 201))
    const { element } = await show(fetchMock)
    const open = () => pick<HTMLButtonElement>(element, '[data-testid="open-form"]')
    open().click()
    const phone = await vi.waitFor(() => pick<HTMLInputElement>(element, 'input[name="phone"]'))
    type(phone, '09000000000')
    pick<HTMLButtonElement>(element, '[data-testid="submit"]').click()
    await vi.waitFor(() => expect(element.querySelector('form')).toBeNull())
    await vi.waitFor(() => expect(document.activeElement).toBe(open()))
    open().click()
    await vi.waitFor(() => pick(element, 'form'))
    pick<HTMLButtonElement>(element, '[data-testid="cancel"]').click()
    await vi.waitFor(() => expect(element.querySelector('form')).toBeNull())
    await vi.waitFor(() => expect(document.activeElement).toBe(open()))
  })

  /** 登録を送り、返事が来ないうちに「書きかけを消してやめる」を押す。返事は answer() で後から返す。 */
  async function abandonWhileSaving(...later: Response[]) {
    let answer!: (r: Response) => void
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(json([]))
      .mockImplementationOnce(() => new Promise<Response>((resolve) => { answer = resolve }))
    for (const response of later) fetchMock.mockResolvedValueOnce(response)
    const { element } = await show(fetchMock)
    pick<HTMLButtonElement>(element, '[data-testid="open-form"]').click()
    const phone = await vi.waitFor(() => pick<HTMLInputElement>(element, 'input[name="phone"]'))
    type(phone, '09000000000')
    pick<HTMLButtonElement>(element, '[data-testid="submit"]').click()
    pick<HTMLButtonElement>(element, '[data-testid="cancel"]').click()
    const drop = await vi.waitFor(() => pick<HTMLButtonElement>(element, '[data-testid="drop"]'))
    drop.click()
    await vi.waitFor(() => expect(element.querySelector('form')).toBeNull())
    return { element, fetchMock, answer: (r: Response) => answer(r) }
  }

  it('保存中にやめたら、すぐ知らせを出し、返事が届いてから一覧を読み直す', async () => {
    const { element, fetchMock, answer } = await abandonWhileSaving(json([item(1, '花子')]))
    expect(pick(element, '[data-testid="notice"]').textContent).toContain('保存できたか分かりません')
    expect(element.textContent).toContain('読み込んでいます')
    expect(fetchMock).toHaveBeenCalledTimes(2) // 返事の前には読み直さない
    answer(json(item(1, '花子'), 201))
    await vi.waitFor(() => expect(rows(element)).toHaveLength(1))
    expect(fetchMock).toHaveBeenCalledTimes(3)
  })

  it('読み直しを待つ間に次の登録をしても、その行は古い一覧で消えない', async () => {
    const { element, answer, fetchMock } = await abandonWhileSaving()
    let reload!: (r: Response) => void
    fetchMock
      .mockImplementationOnce(() => new Promise<Response>((resolve) => { reload = resolve }))
      .mockResolvedValueOnce(json(item(2, '次郎'), 201))
    answer(json(item(1, '花子'), 201))
    await vi.waitFor(() => expect(fetchMock).toHaveBeenCalledTimes(3))
    pick<HTMLButtonElement>(element, '[data-testid="open-form"]').click()
    const phone = await vi.waitFor(() => pick<HTMLInputElement>(element, 'input[name="phone"]'))
    type(phone, '09000000001')
    pick<HTMLButtonElement>(element, '[data-testid="submit"]').click()
    await vi.waitFor(() => expect(element.querySelector('form')).toBeNull())
    reload(json([item(1, '花子')])) // 次郎を保存する前に読まれた一覧
    await vi.waitFor(() => expect(rows(element)).toHaveLength(2))
    expect(rows(element)[0].textContent).toContain('次郎')
  })

  /** 一覧が読めなかった後に、登録だけ成功させる。reload は、その後の読み直しの返事。 */
  async function saveAfterListError(reload: Response) {
    const fetchMock = vi.fn()
      .mockRejectedValueOnce(new Error('boom'))
      .mockResolvedValueOnce(json(item(2, '花子'), 201))
      .mockResolvedValueOnce(reload)
    const { element } = await show(fetchMock)
    pick<HTMLButtonElement>(element, '[data-testid="open-form"]').click()
    const phone = await vi.waitFor(() => pick<HTMLInputElement>(element, 'input[name="phone"]'))
    type(phone, '09000000000')
    pick<HTMLButtonElement>(element, '[data-testid="submit"]').click()
    await vi.waitFor(() => expect(element.querySelector('form')).toBeNull())
    await vi.waitFor(() => expect(fetchMock).toHaveBeenCalledTimes(3))
    await vi.waitFor(() => expect(element.textContent).not.toContain('読み込んでいます'))
    return element
  }

  it('一覧が読めなかった後に登録できたら、一覧を読み直す', async () => {
    const element = await saveAfterListError(json([item(2, '花子'), item(1, '太郎')]))
    await vi.waitFor(() => expect(rows(element)).toHaveLength(2))
    expect(pick(element, '[data-tab="ALL"]').textContent).toContain('（2）')
  })

  it('読み直しも失敗したら、登録した行と理由を両方出し、件数は出さない（1 件しか無いと取り違えない）', async () => {
    const element = await saveAfterListError(json({}, 500))
    expect(rows(element)).toHaveLength(1)
    expect(pick(element, '[data-testid="list-error"]').textContent).toContain('うまくいきませんでした')
    expect(pick(element, '[data-tab="ALL"]').textContent).not.toContain('（')
  })

  it('やめると、入力欄が閉じて、一覧は変わらない', async () => {
    const { element } = await show(vi.fn().mockResolvedValue(json([item(1, '太郎')])))
    pick<HTMLButtonElement>(element, '[data-testid="open-form"]').click()
    await vi.waitFor(() => pick(element, 'form'))
    pick<HTMLButtonElement>(element, '[data-testid="cancel"]').click()
    await vi.waitFor(() => expect(element.querySelector('form')).toBeNull())
    expect(rows(element)).toHaveLength(1)
  })
})
