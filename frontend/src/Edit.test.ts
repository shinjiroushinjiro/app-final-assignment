import { afterEach, describe, expect, it, vi } from 'vitest'
import { nextTick } from 'vue'
import App from './App.vue'
import { mount, pick, press, type } from './testing'
import { formatPickup, missingFields, todayInJapan } from './text'

const json = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })
const record = (over: Record<string, unknown> = {}) => ({
  id: 1, customerName: '花子', phone: '09000000000', status: 'ON_HOLD', receivedAt: '2026-12-09T21:30:00',
  requestDetail: null, budget: null, pickupDate: null, pickupTime: null, version: 1,
  receiveWay: null, postalCode: null, prefecture: null, city: null, building: null, paymentMethod: null, paid: false,
  cardMessage: null, noCard: false, ...over,
})
const full = {
  requestDetail: '花束', budget: '3000円', pickupDate: '2027-12-24', pickupTime: '午前中',
  receiveWay: 'VISIT', paymentMethod: 'CASH',
}
const emptyOrder = {
  receiveWay: '', postalCode: '', prefecture: '', city: '', building: '', paymentMethod: '', paid: false,
  cardMessage: '', consulting: false, callRequested: false, callMemo: '', memo: '',
}

/** 選ぶ欄（select）や、チェックの欄を変える。 */
function choose(element: HTMLSelectElement | HTMLInputElement, value: string | boolean) {
  if (typeof value === 'boolean') (element as HTMLInputElement).checked = value
  else element.value = value
  element.dispatchEvent(new Event('change', { bubbles: true }))
}

let current: { unmount: () => void } | undefined
afterEach(() => {
  current?.unmount()
  current = undefined
  vi.unstubAllGlobals()
  document.body.innerHTML = ''
})

/** 一覧を出して、1 件目を開く。replies は、一覧の後の返事（順番どおり）。 */
async function openList(item = record(), ...replies: (Response | Error | Promise<Response>)[]) {
  const fetchMock = vi.fn().mockResolvedValueOnce(json([item]))
  for (const reply of replies) {
    fetchMock.mockImplementationOnce(() => (reply instanceof Error ? Promise.reject(reply) : Promise.resolve(reply)))
  }
  vi.stubGlobal('fetch', fetchMock)
  const view = mount(App)
  current = view
  const element = view.element
  const get = <T extends Element = HTMLButtonElement>(selector: string) => pick<T>(element, selector)
  const has = (selector: string) => element.querySelector(selector) !== null
  await vi.waitFor(() => get('[data-testid="row"], [data-testid="done-fold"]'))
  // 完了の記録は、下にたたんである
  if (!element.querySelector('[data-testid="row"]')) get('[data-testid="done-fold"]').click()
  await vi.waitFor(() => get('[data-testid="row"]'))
  get('[data-testid="row"]').click()
  await vi.waitFor(() => get('[data-testid="edit"]'))
  // 用件とカードの欄は、下に伸びる textarea
  const input = (name: string) => get<HTMLInputElement>(`input[name="${name}"], textarea[name="${name}"]`)
  const click = (testid: string) => get(`[data-testid="${testid}"]`).click()
  const text = (testid: string) => get(`[data-testid="${testid}"]`).textContent ?? ''
  const sent = (call: number) => JSON.parse(fetchMock.mock.calls[call][1].body as string)
  const closed = () => vi.waitFor(() => expect(has('form')).toBe(false))
  const shown = (testid: string) => vi.waitFor(() => get(`[data-testid="${testid}"]`))
  /** 裏側に送った依頼（行き先・方法・中身）。 */
  const requests = () => fetchMock.mock.calls.map(([url, init]) =>
    ({ url, method: init.method, body: init.body ? JSON.parse(init.body as string) : undefined }))
  return { element, fetchMock, get, has, input, click, text, sent, closed, shown, requests }
}

/** [openList] の後、編集の欄を出す。 */
async function openEdit(item = record(), ...replies: (Response | Error | Promise<Response>)[]) {
  const view = await openList(item, ...replies)
  view.get('[data-testid="edit"]').click()
  await vi.waitFor(() => view.get('form'))
  return view
}

describe('画面: 書き足し', () => {
  it('何も打たずに「相談中で保存」して失敗しても、書きかけにはしない。理由は上にも出る', async () => {
    const v = await openEdit(record(), new Error('切れた'))
    v.click('submit-consult')
    await v.shown('form-error-top')
    expect(v.sent(1)).toMatchObject({ consulting: true })
    v.click('cancel')
    await v.closed()
  })

  it('時刻指定から選び方に戻っても、足りない欄の印は残る', async () => {
    const v = await openEdit()
    const marked = () => v.get('[data-testid="slot"]').classList.contains('lack')
    await vi.waitFor(() => expect(marked()).toBe(true))
    v.click('exact')
    await nextTick()
    v.click('exact')
    await vi.waitFor(() => expect(marked()).toBe(true))
  })

  it('開くと、足りない項目を示し、最初の空の欄にカーソルがある', async () => {
    const v = await openEdit()
    // 案内の順番は、画面の欄の順番と同じ
    expect(v.text('need')).toContain('用件・受取日・受取の時刻・受け取り方・予算・支払い方法')
    expect(v.text('need')).not.toContain('お名前')
    expect(document.activeElement).toBe(v.input('requestDetail'))
  })

  it('Enter で次の欄に移り、送信しない。変換中の Enter では移らない', async () => {
    const v = await openEdit()
    press(v.input('requestDetail'), 'Enter', true)
    expect(document.activeElement).toBe(v.input('requestDetail'))
    press(v.input('requestDetail'), 'Enter')
    expect(document.activeElement).toBe(v.input('pickupDate')) // 用件の次は、受け取りのまとまり
    expect(v.fetchMock).toHaveBeenCalledTimes(1)
  })

  it('保存すると、版の番号と全部の欄を送り、行が受付中になって、カーソルが行に戻る', async () => {
    const saved = record({ ...full, status: 'ACCEPTED', version: 2 })
    const v = await openEdit(record(), json(saved))
    type(v.input('requestDetail'), '花束')
    type(v.input('budget'), '3000円')
    type(v.input('pickupDate'), '2027-12-24')
    v.click('slot')
    await v.shown('slots')
    v.get('[data-slot="午前中"]').click()
    choose(v.get<HTMLSelectElement>('select[name="receiveWay"]'), 'VISIT')
    choose(v.get<HTMLSelectElement>('select[name="paymentMethod"]'), 'CASH')
    // メッセージカードは、触らなくても「カードなし」
    expect(v.input('cardMessage').value).toBe('カードなし')
    await vi.waitFor(() => expect(v.text('need')).toContain('受付中」になります'))
    v.click('submit')
    await v.closed()
    expect(v.sent(1)).toEqual({ version: 1, name: '花子', phone: '09000000000', ...emptyOrder, ...full })
    expect(v.fetchMock.mock.calls[1][0]).toBe('/api/inquiries/1')
    expect(v.text('row')).toContain('受付中')
    expect(v.text('row')).toContain('2027/12/24 午前中')
    await vi.waitFor(() => expect(document.activeElement).toBe(v.get('[data-row="1"]')))
  })

  it('配達を選ぶとお届け先が出て、都道府県と市区町村が足りない項目になる。郵便番号は半角に直す', async () => {
    const v = await openEdit(record(), json(record({ version: 2 })))
    expect(v.has('[data-testid="address"]')).toBe(false)
    choose(v.get<HTMLSelectElement>('select[name="receiveWay"]'), 'DELIVERY')
    await v.shown('address')
    expect(v.text('need')).toContain('都道府県・市区町村と番地')
    type(v.input('postalCode'), '０００－００００')
    type(v.input('city'), '架空市見本町1-1')
    v.click('submit')
    await v.closed()
    expect(v.sent(1)).toMatchObject({ receiveWay: 'DELIVERY', postalCode: '000-0000', city: '架空市見本町1-1' })
  })

  it('お届け先を打った後に来店へ変えると、保存されないことを先に知らせる', async () => {
    const v = await openEdit(record({ receiveWay: 'DELIVERY', city: '架空市' }))
    choose(v.get<HTMLSelectElement>('select[name="receiveWay"]'), 'VISIT')
    await v.shown('address-dropped')
  })

  it('メッセージカードは最初「カードなし」。欄を押すと空になって打て、「カードなし」で消し、もう一度で戻す', async () => {
    const v = await openEdit()
    const field = v.input('cardMessage')
    const option = () => v.get('[data-testid="no-card"]')
    expect(field.value).toBe('カードなし')
    field.focus()
    await vi.waitFor(() => expect(field.value).toBe(''))
    expect(option().getAttribute('aria-pressed')).toBe('true')
    type(field, 'おめでとう')
    await vi.waitFor(() => expect(option().getAttribute('aria-pressed')).toBe('false'))
    option().click()
    await vi.waitFor(() => expect(field.value).toBe(''))
    option().click()
    await vi.waitFor(() => expect(field.value).toBe('おめでとう'))
    v.input('budget').focus()
    await vi.waitFor(() => expect(v.has('[data-testid="no-card"]')).toBe(false))
    expect(field.value).toBe('おめでとう')
    // 「カードなし」と打っても、文面にはしない
    field.focus()
    type(field, 'カードなし')
    await nextTick()
    v.input('budget').focus()
    await vi.waitFor(() => expect(field.value).toBe('カードなし'))
    field.focus()
    await vi.waitFor(() => expect(field.value).toBe(''))
  })

  it('「電話する」でメモの欄が出て、保留になると知らせる。「電話しない」に戻してもメモは残して送る', async () => {
    const v = await openEdit(record(full), json(record({ ...full, version: 2 })))
    const memo = () => v.element.querySelector<HTMLTextAreaElement>('textarea[name="callMemo"]')
    const select = (name: string) => v.get<HTMLSelectElement>(`select[name="${name}"]`)
    expect(memo()).toBeNull()
    // 値が true / false の欄は、何番目かで選ぶ（0: しない、1: する）
    const pickAt = (name: string, index: number) => {
      select(name).selectedIndex = index
      select(name).dispatchEvent(new Event('change', { bubbles: true }))
    }
    pickAt('callRequested', 1)
    await vi.waitFor(() => expect(v.text('need')).toContain('「保留」になります'))
    type(v.get<HTMLInputElement>('textarea[name="callMemo"]'), '在庫を確かめる')
    pickAt('callRequested', 0)
    await vi.waitFor(() => expect(memo()).toBeNull())
    v.click('submit-consult')
    await v.closed()
    expect(v.sent(1)).toMatchObject({ consulting: true, callRequested: false, callMemo: '在庫を確かめる' })
  })

  it('相談中の記録は「相談中のまま保存」が目立つ。「保存」を押すと、相談中をやめて送る', async () => {
    const consulting = { ...full, status: 'CONSULTING' as const, consulting: true }
    const v = await openEdit(record(consulting), json(record({ ...full, version: 2 })))
    expect(v.text('need')).toContain('相談中のまま保存')
    expect(v.text('submit-consult')).toContain('相談中のまま保存')
    expect(v.get('[data-testid="submit"]').classList.contains('primary')).toBe(false)
    v.click('submit')
    await v.closed()
    expect(v.sent(1)).toMatchObject({ consulting: false })
  })

  it('完了した記録には「相談中で保存」を出さない', async () => {
    const v = await openEdit(record({ ...full, status: 'DONE', paid: true }))
    expect(v.has('[data-testid="submit-consult"]')).toBe(false)
    expect(v.has('[data-testid="submit-consult-top"]')).toBe(false)
  })

  it('編集は重ねて出し、後ろは触れない。見出しに「編集中」と相手が出る', async () => {
    const v = await openEdit(record({}))
    expect(v.element.querySelector('.overlay h2')?.textContent).toContain('編集中: 花子')
    expect(v.element.querySelector('.brand')?.hasAttribute('inert')).toBe(true)
    expect(v.has('[data-testid="register-from-edit"]')).toBe(true)
    v.click('cancel')
    await vi.waitFor(() => expect(v.has('.overlay')).toBe(false))
    expect(v.element.querySelector('.brand')?.hasAttribute('inert')).toBe(false)
  })

  it('足りない欄にだけ印を付け、入れると外れる', async () => {
    const v = await openEdit(record({}))
    const lack = (selector: string) => v.element.querySelector(selector)!.classList.contains('lack')
    expect(lack('input[name="budget"]')).toBe(true)
    expect(lack('[data-testid="slot"]')).toBe(true)
    expect(lack('[data-testid="exact"]')).toBe(true)
    expect(lack('input[name="name"]')).toBe(false)
    const budget = v.input('budget')
    budget.value = '3000円'
    budget.dispatchEvent(new Event('input'))
    await vi.waitFor(() => expect(lack('input[name="budget"]')).toBe(false))
  })

  it('開くボタンの言葉は「編集」だけ', async () => {
    const v = await openList(record({}))
    expect(v.text('edit').trim()).toBe('編集')
  })

  it('行には電話・カード・メモの「あり・なし」を出し、中身は開くと読める。「あり」には線を引く', async () => {
    const v = await openList(record({ callRequested: true, callMemo: '在庫を確かめる\n折り返す' }))
    expect(v.text('has-call')).toBe('あり')
    expect(v.element.querySelector('[data-testid="has-call"] .mark')).not.toBeNull()
    expect(v.text('has-card')).toBe('なし')
    expect(v.text('has-memo')).toBe('なし')
    expect(v.element.querySelector('[data-testid="has-memo"] .mark')).toBeNull()
    expect(v.text('row')).not.toContain('在庫を確かめる')
    expect(v.text('detail')).toContain('折り返す')
    expect(v.has('[data-testid="need-row"]')).toBe(false)
  })

  it('「なし」を押すと、メモの欄が出てすぐ打てる', async () => {
    const v = await openEdit(record(full))
    expect(v.has('textarea[name="memo"]')).toBe(false)
    v.click('write-memo')
    await vi.waitFor(() => expect(document.activeElement?.getAttribute('name')).toBe('memo'))
  })

  it('「メモをやめる」は欄を閉じるだけで、打った文は残して送る', async () => {
    const v = await openEdit(record({ ...full, memo: '青い花は避ける' }), json(record({ ...full, version: 2 })))
    v.click('write-memo')
    await vi.waitFor(() => expect(v.has('textarea[name="memo"]')).toBe(false))
    expect(v.text('write-memo')).toContain('中身は残っています')
    v.click('write-memo')
    await vi.waitFor(() => expect(v.element.querySelector<HTMLTextAreaElement>('textarea[name="memo"]')?.value).toBe('青い花は避ける'))
    v.click('write-memo')
    v.click('submit')
    await v.closed()
    expect(v.sent(1)).toMatchObject({ memo: '青い花は避ける' })
  })

  it('メモがあれば欄が出ている。受けた日時は直した時だけ送る', async () => {
    const v = await openEdit(record({ ...full, memo: '青い花は避ける\n夕方に連絡' }), json(record({ ...full, version: 2 })))
    expect(v.element.querySelector<HTMLTextAreaElement>('textarea[name="memo"]')?.value).toBe('青い花は避ける\n夕方に連絡')
    expect(v.text('has-memo')).toBe('あり')
    expect(v.has('input[name="receivedAt"]')).toBe(false)
    v.click('fix-received')
    await vi.waitFor(() => expect(document.activeElement).toBe(v.input('receivedAt')))
    type(v.input('receivedAt'), '2026-12-01T09:30')
    v.click('submit')
    await v.closed()
    expect(v.sent(1)).toMatchObject({ memo: '青い花は避ける\n夕方に連絡', receivedAt: '2026-12-01T09:30' })
  })

  it('一覧と開いた内容に、支払いと受け取り方が出る', async () => {
    const v = await openEdit(record({ ...full, paid: true }))
    expect(v.text('paid').trim()).toBe('済み')
    expect(v.text('row')).toContain('来店')
    expect(v.text('row')).toContain('現金')
    // 開いた中には、行に出ている項目を重ねて出さない
    expect(v.text('detail')).not.toContain('来店')
    expect(v.text('detail')).not.toContain('現金')
    expect(v.text('detail')).not.toContain('お届け先')
  })

  const accepted = { ...full, status: 'ACCEPTED' as const }

  it('受付中は、支払いで完了ボタンの言葉が変わる。押すと版の番号を送り、返事の状態になる', async () => {
    const v = await openList(record(accepted), json(record({ ...accepted, status: 'UNPAID', version: 2 })))
    expect(v.text('complete').trim()).toBe('完了（未払い）')
    v.click('complete')
    await v.shown('unpaid-note')
    expect(v.requests()[1]).toEqual({ url: '/api/inquiries/1/complete', method: 'POST', body: { version: 1 } })
    expect(v.has('[data-testid="complete"]')).toBe(false)
    expect(v.has('[data-testid="reopen"]')).toBe(true)
  })

  it('完了は取り消せる。保留の行には、完了のボタンを出さない', async () => {
    const v = await openList(record({ ...accepted, status: 'DONE', paid: true }), json(record({ version: 2 })))
    v.click('reopen')
    await vi.waitFor(() => expect(v.has('[data-testid="reopen"]')).toBe(false))
    expect(v.requests()[1].url).toBe('/api/inquiries/1/reopen')
    expect(v.has('[data-testid="complete"]')).toBe(false)
  })

  it('完了が古い内容で断られたら、一覧を読み直して知らせる', async () => {
    const latest = record({ ...accepted, paid: true, version: 2 })
    const v = await openList(record(accepted), json({ message: 'ほかで変更されています' }, 409), json([latest]))
    v.click('complete')
    await v.shown('notice')
    expect(v.text('notice')).toContain('できませんでした')
    await vi.waitFor(() => expect(v.text('complete').trim()).toBe('完了'))
  })

  it('完了の返事が来なければ、分からないと知らせて読み直す', async () => {
    const v = await openList(record(accepted), new TypeError('切れた'), json([record(accepted)]))
    v.click('complete')
    await v.shown('notice')
    expect(v.text('notice')).toContain('保存できたか分かりません')
  })

  it('完了の返事を待つ間はボタンが「保存中…」になる。その間に開いた登録の欄から、カーソルを奪わない', async () => {
    let reply: (response: Response) => void = () => {}
    const v = await openList(record(accepted), new Promise<Response>((resolve) => { reply = resolve }))
    v.click('complete')
    await vi.waitFor(() => expect(v.text('complete').trim()).toBe('保存中…'))
    v.click('open-form')
    await vi.waitFor(() => expect(document.activeElement).toBe(v.input('name')))
    reply(json(record({ ...accepted, status: 'UNPAID', version: 2 })))
    await v.shown('unpaid-note')
    await new Promise((resolve) => setTimeout(resolve, 0))
    expect(document.activeElement).toBe(v.input('name'))
  })

  it('完了した記録の支払いを「まだ」にすると、未払いになると先に知らせる', async () => {
    const v = await openEdit(record({ ...accepted, status: 'DONE', paid: true }))
    expect(v.text('need')).toContain('「完了」のまま')
    choose(v.get<HTMLSelectElement>('select[name="paid"]'), 'false')
    await vi.waitFor(() => expect(v.text('need')).toContain('「未払い」になります'))
  })

  it('入力を断られたら、理由を出して、打った内容を残す。直して保存し直せる', async () => {
    const v = await openEdit(record(), json({ message: '予算は 20 文字までです' }, 400), json(record({ version: 2 })))
    type(v.input('budget'), '3000円')
    v.click('submit')
    await v.shown('form-error')
    expect(v.text('form-error')).toContain('予算は 20 文字まで')
    expect(v.input('budget').value).toBe('3000円')
    expect(v.has('[data-testid="reload"]')).toBe(false)
    v.click('submit')
    await v.closed()
  })

  it('古い内容だったら、読み込むと、直していない欄は最新になり、直した欄は残る。もう一度保存できる', async () => {
    const latest = record({ requestDetail: 'アレンジ', budget: '5000円', version: 3 })
    const v = await openEdit(record(), json({ message: 'ほかで変更されています。読み直してください' }, 409),
      json([latest]), json({ ...latest, budget: '3000円', version: 4 }))
    type(v.input('budget'), '3000円')
    v.click('submit')
    await v.shown('reload')
    expect(v.text('form-error')).toContain('ほかで変更されています')
    v.click('reload')
    await v.shown('conflicts')
    expect(v.input('requestDetail').value).toBe('アレンジ')
    expect(v.input('budget').value).toBe('3000円')
    expect(v.text('conflicts')).toContain('予算（保存されていた内容: 5000円）')
    v.click('submit')
    await v.closed()
    expect(v.sent(3).version).toBe(3)
    expect(v.sent(3).requestDetail).toBe('アレンジ')
  })

  it('返事が来なかったら、閉じずに確かめる手段を出す。保存されていれば、そう伝える', async () => {
    const stored = record({ budget: '3000円', version: 2 })
    const v = await openEdit(record(), new Error('timeout'), json([stored]))
    type(v.input('budget'), '3000円')
    v.click('submit')
    await v.shown('reload')
    expect(v.text('form-error')).toContain('保存できたか分かりません')
    // 欄の下まで見なくても押せるように、上の知らせの下のボタンでも読み込める
    v.click('reload-top')
    await vi.waitFor(() => expect(v.text('form-error')).toContain('保存されていました'))
    v.click('cancel') // 書きかけは無いので、確認は出ない
    await v.closed()
    expect(v.text('row')).toContain('保留')
  })

  it('一度「やめる」を押して続けた後でも、保存されていれば、書きかけにしない', async () => {
    const stored = record({ budget: '3000円', version: 2 })
    const v = await openEdit(record(), new Error('timeout'), json([stored]))
    type(v.input('budget'), '3000円')
    v.click('cancel')
    await v.shown('keep')
    v.click('keep')
    v.click('submit')
    await v.shown('reload')
    v.click('reload')
    await vi.waitFor(() => expect(v.text('form-error')).toContain('保存されていました'))
    v.click('cancel')
    await v.closed()
  })

  it('もう一度保存している間は、「最新の内容を読み込む」を押せない', async () => {
    const v = await openEdit(record(), json({ message: 'ほかで変更されています。読み直してください' }, 409),
      new Promise<Response>(() => {}))
    type(v.input('budget'), '3000円')
    v.click('submit')
    await v.shown('reload')
    v.click('submit')
    await nextTick()
    expect(v.get('[data-testid="reload"]').disabled).toBe(true)
    expect(v.get('[data-testid="reload-top"]').disabled).toBe(true)
  })

  it('読み込みも失敗したら、理由を出し、もう一度読み込める', async () => {
    const v = await openEdit(record(), new Error('timeout'), new Error('still'), json([record()]))
    type(v.input('budget'), '3000円')
    v.click('submit')
    await v.shown('reload')
    v.click('reload')
    await vi.waitFor(() => expect(v.text('form-error')).toContain('つながりません'))
    expect(v.input('budget').value).toBe('3000円')
    v.click('reload')
    await vi.waitFor(() => expect(v.text('form-error')).toContain('もう一度「保存」'))
  })

  it('削除されていたら、保存を押せなくする。やめることはできる', async () => {
    const v = await openEdit(record(), json({ message: 'この記録は削除されています' }, 404))
    type(v.input('budget'), '3000円')
    v.click('submit')
    await vi.waitFor(() => expect(v.get('[data-testid="submit"]').disabled).toBe(true))
    expect(v.text('form-error')).toContain('削除されています')
    v.click('cancel')
    await v.shown('drop')
    v.click('drop')
    await v.closed()
  })

  it('保存中は、もう一度送らない。やめたら知らせを出し、返事の後に読み直す', async () => {
    let answer!: (r: Response) => void
    const slow = new Promise<Response>((resolve) => { answer = resolve })
    const stored = record({ budget: '3000円', version: 2 })
    const v = await openEdit(record(), slow, json([stored]))
    type(v.input('budget'), '3000円')
    v.click('submit')
    v.click('submit')
    await vi.waitFor(() => expect(v.input('budget').matches(':disabled')).toBe(true)) // 保存中は打てない
    v.click('cancel')
    await v.shown('drop')
    v.click('drop')
    await v.closed()
    expect(v.text('notice')).toContain('保存できたか分かりません')
    expect(v.fetchMock).toHaveBeenCalledTimes(2)
    answer(json(stored))
    await vi.waitFor(() => expect(v.fetchMock).toHaveBeenCalledTimes(3))
  })

  it('保存中に「＋ 登録」へ移っても、「保存できたか分かりません」の知らせは消えない', async () => {
    const slow = new Promise<Response>(() => {})
    const v = await openEdit(record(), slow)
    type(v.input('budget'), '3000円')
    v.click('submit')
    v.click('open-form')
    await v.shown('drop')
    v.click('drop')
    await vi.waitFor(() => expect(v.has('form[aria-label="編集"]')).toBe(false))
    expect(v.has('input[name="phone"]')).toBe(true)
    expect(v.text('notice')).toContain('保存できたか分かりません')
  })

  it('書きかけがある時にやめると確認し、「続ける」で元の欄に戻る。Esc でも同じ', async () => {
    const v = await openEdit()
    v.input('budget').focus()
    type(v.input('budget'), '3000円')
    press(v.input('budget'), 'Escape')
    await v.shown('keep')
    v.click('keep')
    await vi.waitFor(() => expect(document.activeElement).toBe(v.input('budget')))
    expect(v.input('budget').value).toBe('3000円')
  })

  it('編集の途中でも「＋ 登録」を押せる。書きかけは確かめてから消し、登録の欄にカーソルが行く', async () => {
    const v = await openEdit()
    type(v.input('budget'), '3000円')
    v.click('open-form')
    await v.shown('drop')
    v.click('drop')
    await vi.waitFor(() => expect(v.has('form[aria-label="編集"]')).toBe(false))
    await vi.waitFor(() => expect(document.activeElement).toBe(v.input('name')))
    await new Promise((resolve) => setTimeout(resolve, 20))
    expect(document.activeElement).toBe(v.input('name'))
    // 登録の欄を開いている間は、編集の代わりに、そこへ戻るボタン。打ちかけの欄に戻る
    expect(v.has('[data-testid="edit"]')).toBe(false)
    expect(v.element.querySelector('[role="tooltip"]')?.textContent).toContain('電話の登録を済ませてください')
    v.input('budget').focus()
    v.get('[data-testid="back-to-form"]').focus()
    v.click('back-to-form')
    expect(document.activeElement).toBe(v.input('budget'))
  })

  it('受取日が打ちかけの時は、送らずに知らせる（前の日付を黙って消さない）', async () => {
    const v = await openEdit(record({ pickupDate: '2027-12-24' }))
    const date = v.input('pickupDate')
    Object.defineProperty(date, 'validity', { value: { badInput: true } })
    v.click('submit')
    await v.shown('form-error')
    expect(v.text('form-error')).toContain('最後まで入っていません')
    expect(v.fetchMock).toHaveBeenCalledTimes(1)
  })

  it('過ぎた受取日は注意を出す', async () => {
    const v = await openEdit()
    type(v.input('pickupDate'), '2020-01-01')
    await v.shown('past')
  })

  it('時刻指定は Enter で決定し、もう一度押すと取り消す。Esc は一覧だけ閉じる', async () => {
    const v = await openEdit()
    v.click('slot')
    await v.shown('slots')
    press(v.get('[data-testid="slot"]'), 'Escape')
    await vi.waitFor(() => expect(v.has('[data-testid="slots"]')).toBe(false))
    expect(v.has('form')).toBe(true)
    v.click('exact')
    await vi.waitFor(() => expect(document.activeElement).toBe(v.input('pickupTime')))
    type(v.input('pickupTime'), '17:00')
    press(v.input('pickupTime'), 'Enter')
    await vi.waitFor(() => expect(v.text('slot')).toContain('17:00（時刻指定）'))
    v.click('exact')
    await vi.waitFor(() => expect(v.text('slot')).toContain('時刻を選ぶ'))
  })

  it('行を開くと内容と足りない項目が出て、もう一度押すと閉じる', async () => {
    const v = await openEdit()
    v.click('cancel')
    await v.closed()
    expect(v.text('detail')).toContain('12月9日')
    expect(v.text('need-row')).toContain('用件')
    v.click('row')
    await vi.waitFor(() => expect(v.has('[data-testid="detail"]')).toBe(false))
  })
})

describe('文字の整え', () => {
  it('足りない項目は、空白だけも空と数える', () => {
    expect(missingFields({ name: ' 　', ...full })).toEqual(['お名前'])
    expect(missingFields({ name: '花子', ...full })).toEqual([])
  })

  it('受取日時は、今年なら月日だけ。無ければ「未記入」', () => {
    expect(formatPickup('2026-12-24', '午前中', 2026)).toBe('12/24 午前中')
    expect(formatPickup('2027-01-05', null, 2026)).toBe('2027/1/5')
    expect(formatPickup(null, null)).toBe('未記入')
  })

  it('今日は日本時間で決める', () => {
    expect(todayInJapan(new Date('2026-12-09T15:30:00Z'))).toBe('2026-12-10')
  })
})
