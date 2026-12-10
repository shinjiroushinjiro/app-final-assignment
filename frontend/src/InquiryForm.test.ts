import { afterEach, describe, expect, it, vi } from 'vitest'
import InquiryForm from './InquiryForm.vue'
import { leave, mount, pick, press, type } from './testing'

const saved = { id: 7, customerName: '花子', phone: '09000000000', status: 'ON_HOLD', receivedAt: '2026-12-09T21:30:00' }
const json = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })

let current: { unmount: () => void } | undefined
function open() {
  const onSaved = vi.fn()
  const onCancel = vi.fn()
  const onUncertain = vi.fn()
  const onAbandon = vi.fn()
  const view = mount(InquiryForm, { onSaved, onCancel, onUncertain, onAbandon })
  current = view
  const name = pick<HTMLInputElement>(view.element, 'input[name="name"]')
  const phone = pick<HTMLInputElement>(view.element, 'input[name="phone"]')
  const submit = () => pick<HTMLButtonElement>(view.element, '[data-testid="submit"]')
  const cancel = () => pick<HTMLButtonElement>(view.element, '[data-testid="cancel"]')
  return { view, name, phone, submit, cancel, onSaved, onCancel, onUncertain, onAbandon }
}
const settle = () => vi.waitFor(() => undefined, { interval: 1 })

afterEach(() => {
  current?.unmount()
  current = undefined
  vi.unstubAllGlobals()
  document.body.innerHTML = ''
})

describe('登録の欄: 入力の動き', () => {
  it('開くと、最初の欄（お名前）に、カーソルがある', () => {
    const { name } = open()
    expect(document.activeElement).toBe(name)
  })

  it('お名前で Enter を押すと、電話番号に移る。送信はしない', async () => {
    const fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
    const { name, phone } = open()
    expect(press(name, 'Enter')).toBe(true) // 初期の動き（送信）は止められる
    expect(document.activeElement).toBe(phone)
    await settle()
    expect(fetchMock).not.toHaveBeenCalled()
  })

  it('Enter は次の欄へ。最後の欄で押しても、登録されない。ボタンへも移らない', async () => {
    const fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
    const { phone } = open()
    phone.focus()
    type(phone, '09000000000')
    expect(press(phone, 'Enter')).toBe(true)
    expect(document.activeElement?.getAttribute('name')).toBe('requestDetail')
    // 受取日の次は受取の時刻。時刻のボタンの Enter は、開かずに次の欄へ
    const date = document.querySelector<HTMLInputElement>('input[name="pickupDate"]')!
    date.focus()
    press(date, 'Enter')
    const time = document.activeElement as HTMLElement
    expect(time.getAttribute('data-testid')).toBe('slot')
    expect(press(time, 'Enter')).toBe(true)
    expect(document.activeElement?.getAttribute('name')).toBe('receiveWay')
    // こちらから電話の次はメモのボタン。そこの Enter は止めない（押して、欄を開く）
    const call = document.querySelector<HTMLSelectElement>('select[name="callRequested"]')!
    call.focus()
    press(call, 'Enter')
    const memo = document.activeElement as HTMLElement
    expect(memo.getAttribute('data-testid')).toBe('write-memo')
    expect(press(memo, 'Enter')).toBe(false)
    await settle()
    expect(fetchMock).not.toHaveBeenCalled()
  })

  it('時刻は矢印キーで選べる。指定中はボタンが「やめる」になり、押すと戻る', async () => {
    const { view } = open()
    const q = <T extends HTMLElement>(s: string) => pick<T>(view.element, s)
    const slot = () => q<HTMLButtonElement>('[data-testid="slot"]')
    slot().focus()
    press(slot(), 'ArrowDown')
    await vi.waitFor(() => expect(document.activeElement?.getAttribute('data-slot')).toBe('午前中'))
    const move = (key: string, expected: string) => {
      press(document.activeElement as HTMLElement, key)
      expect(document.activeElement?.getAttribute('data-slot')).toBe(expected)
    }
    move('ArrowDown', '9〜10時')
    move('ArrowRight', '13〜14時')
    move('ArrowRight', '14〜15時')
    move('ArrowUp', '午後中')
    move('ArrowLeft', '午前中')
    move('ArrowRight', '午後中')
    ;(document.activeElement as HTMLButtonElement).click()
    await vi.waitFor(() => expect(slot().textContent).toContain('午後中'))
    const exact = () => q<HTMLButtonElement>('[data-testid="exact"]')
    expect(exact().textContent?.trim()).toBe('時刻指定')
    exact().click()
    await vi.waitFor(() => expect(exact().textContent?.trim()).toBe('やめる'))
    exact().click()
    await vi.waitFor(() => expect(exact().textContent?.trim()).toBe('時刻指定'))
    expect(slot().textContent).toContain('時刻を選ぶ')
  })

  it('漢字の変換を確定する Enter では、動かない', () => {
    const { name } = open()
    expect(press(name, 'Enter', true)).toBe(false)
    expect(document.activeElement).toBe(name)
  })

  it('ボタンの上の Enter は、そのボタンを押す（止めない）', () => {
    const { submit } = open()
    expect(press(submit(), 'Enter')).toBe(false)
  })

  it('電話番号は、全角で打っても、欄を離れた時に半角に直る', async () => {
    const { phone } = open()
    type(phone, '０９０－１２３４－５６７８')
    leave(phone)
    await vi.waitFor(() => expect(phone.value).toBe('090-1234-5678'))
  })

  it('携帯などの番号は、打つそばからハイフンが入る。12 けた目は入らない', () => {
    const { phone } = open()
    let typed = ''
    for (const digit of '090123456789') {
      typed = phone.value + digit
      type(phone, typed)
    }
    expect(phone.value).toBe('090-1234-5678')
    expect(phone.placeholder).toBe('090-0000-0000')
  })

  it('どの番号にもハイフンが入る（10 けたは 3-3-4）。長い番号の貼り付けは削らない', () => {
    const { phone } = open()
    type(phone, '0422123456')
    expect(phone.value).toBe('042-212-3456')
    type(phone, '')
    type(phone, '99999999999')
    expect(phone.value).toBe('999-9999-9999')
    type(phone, '')
    type(phone, '0312345678')
    expect(phone.value).toBe('03-1234-5678')
    type(phone, '')
    type(phone, '09012345678999')
    expect(phone.value).toBe('09012345678999')
  })

  it('0 で始まらない番号は、打っている時に知らせる', async () => {
    const { view, phone } = open()
    type(phone, '999')
    await vi.waitFor(() => expect(view.element.querySelector('[data-testid="phone-start"]')).not.toBeNull())
    type(phone, '')
    type(phone, '090')
    await vi.waitFor(() => expect(view.element.querySelector('[data-testid="phone-start"]')).toBeNull())
  })

  it('欄の長さの上限を付けている（名前 10・電話番号 20）', () => {
    const { name, phone } = open()
    expect(name.maxLength).toBe(10)
    expect(phone.maxLength).toBe(20)
  })
})

describe('登録の欄: 保存', () => {
  it('保存できたら、返ってきた 1 件を知らせる。送るのは、半角に直した電話番号', async () => {
    const fetchMock = vi.fn().mockResolvedValue(json(saved, 201))
    vi.stubGlobal('fetch', fetchMock)
    const { name, phone, submit, onSaved } = open()
    type(name, '花子')
    type(phone, '０９０００００００００００') // 保存の直前にも直す（欄を離れていなくても）
    submit().click()
    await vi.waitFor(() => expect(onSaved).toHaveBeenCalledWith(saved))
    const body = JSON.parse((fetchMock.mock.calls[0][1] as RequestInit).body as string)
    expect(body).toEqual({ name: '花子', phone: '0900000000000' })
  })

  it('上と下の「相談中で登録」は、相談として送る', async () => {
    for (const id of ['submit-consult', 'submit-consult-top']) {
      const fetchMock = vi.fn().mockResolvedValue(json(saved, 201))
      vi.stubGlobal('fetch', fetchMock)
      const { view, phone, onSaved } = open()
      type(phone, '09000000000')
      pick<HTMLButtonElement>(view.element, `[data-testid="${id}"]`).click()
      await vi.waitFor(() => expect(onSaved).toHaveBeenCalled())
      expect(JSON.parse((fetchMock.mock.calls[0][1] as RequestInit).body as string).consulting).toBe(true)
      view.unmount()
      document.body.innerHTML = ''
    }
  })

  it('全部の欄を打って、そのまま送れる。返事を待つ間は、欄も 4 つの登録ボタンも押せない', async () => {
    const fetchMock = vi.fn(() => new Promise<Response>(() => {}))
    vi.stubGlobal('fetch', fetchMock)
    const { view, phone, submit } = open()
    type(phone, '09000000000')
    type(pick<HTMLInputElement>(view.element, '[name="requestDetail"]'), '花束')
    type(pick<HTMLInputElement>(view.element, 'input[name="budget"]'), '3000')
    type(pick<HTMLInputElement>(view.element, 'input[name="pickupDate"]'), '2027-01-05')
    submit().click()
    await vi.waitFor(() => expect(submit().disabled).toBe(true))
    expect(pick<HTMLFieldSetElement>(view.element, 'fieldset').disabled).toBe(true)
    for (const id of ['submit-top', 'submit-consult-top', 'submit-consult']) {
      expect(pick<HTMLButtonElement>(view.element, `[data-testid="${id}"]`).disabled).toBe(true)
    }
    const body = JSON.parse((fetchMock.mock.calls[0] as unknown as [string, RequestInit])[1].body as string)
    expect(body).toEqual({ name: '', phone: '090-0000-0000', requestDetail: '花束', budget: '3000', pickupDate: '2027-01-05' })
  })

  it('返事を待つ間は「保存中…」で押せない。連打しても 1 回だけ送る', async () => {
    let answer!: (r: Response) => void
    const fetchMock = vi.fn(() => new Promise<Response>((resolve) => { answer = resolve }))
    vi.stubGlobal('fetch', fetchMock)
    const { phone, submit, onSaved } = open()
    type(phone, '09000000000')
    submit().click()
    await vi.waitFor(() => expect(submit().disabled).toBe(true))
    expect(submit().textContent).toContain('保存中')
    submit().click()
    submit().click()
    expect(fetchMock).toHaveBeenCalledTimes(1)
    answer(json(saved, 201))
    await vi.waitFor(() => expect(onSaved).toHaveBeenCalledTimes(1))
  })

  it('失敗したら、入力を残したまま、理由を出す。もう一度押せる', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(json({ message: '電話番号の数字は、10〜11 けたで入力してください' }, 400)))
    const { name, phone, submit, onSaved, view } = open()
    type(name, '花子')
    type(phone, '123')
    submit().click()
    const error = await vi.waitFor(() => pick<HTMLElement>(view.element, '[data-testid="form-error"]'))
    expect(error.textContent).toContain('10〜11 けた')
    expect(error.getAttribute('role')).toBe('alert')
    expect(name.value).toBe('花子')
    expect(phone.value).toBe('123')
    expect(submit().disabled).toBe(false)
    expect(onSaved).not.toHaveBeenCalled()
  })

  it('返事が来なかった時は、押し直せないよう、「保存できたか分からない」と知らせて閉じてもらう', async () => {
    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new Error('boom: internal')))
    const { phone, submit, onSaved, onUncertain } = open()
    type(phone, '09000000000')
    submit().click()
    await vi.waitFor(() => expect(onUncertain).toHaveBeenCalledTimes(1))
    expect(onSaved).not.toHaveBeenCalled()
    expect(JSON.stringify(onUncertain.mock.calls)).not.toContain('boom')
  })

  it('次の登録の時、前のエラーは消える', async () => {
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(json({ message: '電話番号を入力してください' }, 400))
      .mockResolvedValueOnce(json(saved, 201))
    vi.stubGlobal('fetch', fetchMock)
    const { phone, submit, view, onSaved } = open()
    submit().click()
    await vi.waitFor(() => pick(view.element, '[data-testid="form-error"]'))
    type(phone, '09000000000')
    submit().click()
    await vi.waitFor(() => expect(onSaved).toHaveBeenCalled())
    expect(view.element.querySelector('[data-testid="form-error"]')).toBeNull()
  })
})

describe('登録の欄: やめる', () => {
  it('何も打っていなければ、確かめずに閉じる', () => {
    const { cancel, onCancel } = open()
    cancel().click()
    expect(onCancel).toHaveBeenCalledTimes(1)
  })

  it('書きかけがあれば、消す前に確かめる。続ける、で戻れる', async () => {
    const { name, cancel, onCancel, view } = open()
    type(name, '花子')
    cancel().click()
    await vi.waitFor(() => pick(view.element, '[role="alertdialog"]'))
    expect(onCancel).not.toHaveBeenCalled()
    pick<HTMLButtonElement>(view.element, '[data-testid="keep"]').click()
    await vi.waitFor(() => expect(view.element.querySelector('[role="alertdialog"]')).toBeNull())
    expect(name.value).toBe('花子')
    expect(onCancel).not.toHaveBeenCalled()
  })

  it('「書きかけを消してやめる」で、閉じる', async () => {
    const { phone, cancel, onCancel, view } = open()
    type(phone, '0900')
    cancel().click()
    await vi.waitFor(() => pick(view.element, '[data-testid="drop"]'))
    pick<HTMLButtonElement>(view.element, '[data-testid="drop"]').click()
    expect(onCancel).toHaveBeenCalledTimes(1)
  })

  it('書きかけの確認が出たら、「続ける」にカーソルが移り、Esc で「続ける」に戻れる', async () => {
    const { name, cancel, onCancel, view } = open()
    type(name, '花子')
    cancel().click()
    const keep = await vi.waitFor(() => pick<HTMLButtonElement>(view.element, '[data-testid="keep"]'))
    await vi.waitFor(() => expect(document.activeElement).toBe(keep))
    press(keep, 'Escape')
    await vi.waitFor(() => expect(view.element.querySelector('[role="alertdialog"]')).toBeNull())
    expect(onCancel).not.toHaveBeenCalled()
    expect(name.value).toBe('花子')
  })

  it('Esc で、何も打っていなければ閉じ、書きかけがあれば確認を出す', async () => {
    const first = open()
    press(first.name, 'Escape')
    expect(first.onCancel).toHaveBeenCalledTimes(1)
    first.view.unmount()
    document.body.innerHTML = ''
    const second = open()
    type(second.name, '花子')
    press(second.name, 'Escape')
    await vi.waitFor(() => pick(second.view.element, '[role="alertdialog"]'))
    expect(second.onCancel).not.toHaveBeenCalled()
  })

  it('確認を閉じると、直前にいた欄へカーソルが戻る（「続ける」でも Esc でも）', async () => {
    const { name, phone, cancel, view } = open()
    const ask = async () => {
      cancel().focus()
      cancel().click()
      const keep = await vi.waitFor(() => pick<HTMLButtonElement>(view.element, '[data-testid="keep"]'))
      await vi.waitFor(() => expect(document.activeElement).toBe(keep))
      return keep
    }
    phone.focus()
    type(phone, '090')
    const keep = await ask()
    keep.click()
    await vi.waitFor(() => expect(document.activeElement).toBe(phone))
    name.focus()
    press(await ask(), 'Escape')
    await vi.waitFor(() => expect(document.activeElement).toBe(name))
  })

  it('返事を待つ間に消してやめたら、「やめた」ではなく「保存されたか分からない」側で知らせる', async () => {
    vi.stubGlobal('fetch', vi.fn(() => new Promise<Response>(() => {})))
    const { phone, submit, cancel, onCancel, onAbandon, view } = open()
    type(phone, '09000000000')
    submit().click()
    await vi.waitFor(() => expect(submit().disabled).toBe(true))
    cancel().click()
    const drop = await vi.waitFor(() => pick<HTMLButtonElement>(view.element, '[data-testid="drop"]'))
    drop.click()
    expect(onAbandon).toHaveBeenCalledTimes(1)
    expect(onCancel).not.toHaveBeenCalled()
  })

  it('漢字の変換中の Esc では、閉じない', () => {
    const { name, onCancel } = open()
    press(name, 'Escape', true)
    expect(onCancel).not.toHaveBeenCalled()
  })

  it('「やめる」は、「登録」と別の列（右端）に置く', () => {
    const { cancel } = open()
    expect(cancel().classList.contains('cancel')).toBe(true)
  })
})
