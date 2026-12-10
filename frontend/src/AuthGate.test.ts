// @vitest-environment jsdom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import Root from './AuthGate.vue'
import { mount, pick, type } from './testing'

const json = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })
const empty = () => new Response(null, { status: 204 })

/** 裏側のまね。state と一覧の返事を、試験の途中で変えられる。 */
function server(state: 'SETUP' | 'LOGGED_OUT' | 'LOGGED_IN') {
  const s = { state, wrong: false, expired: false, down: false, posts: [] as { path: string; body: string; token?: string }[] }
  vi.stubGlobal('fetch', vi.fn(async (path: string, init: RequestInit) => {
    if (s.down) throw new Error('down')
    if (init.method !== 'GET') {
      s.posts.push({ path, body: String(init.body), token: (init.headers as Record<string, string>)['X-XSRF-TOKEN'] })
    }
    if (path === '/api/session') return json({ state: s.state })
    if (path === '/api/setup') { s.state = 'LOGGED_OUT'; return empty() }
    if (path === '/api/login') {
      if (s.wrong) return json({ message: 'パスワードが違います' }, 401)
      s.state = 'LOGGED_IN'
      s.expired = false
      return empty()
    }
    if (path === '/api/logout') { s.state = 'LOGGED_OUT'; return empty() }
    if (s.expired) return json({ message: 'ログインしてください' }, 401)
    if (path === '/api/staff') return json([{ id: 1, name: '花村', manager: true }, { id: 2, name: '森', manager: false }])
    return init.method === 'GET' ? json([]) : json({ message: 'x' }, 500)
  }))
  return s
}

let view: ReturnType<typeof mount>

beforeEach(() => { document.cookie = 'XSRF-TOKEN=test-token' })

afterEach(() => {
  view.unmount()
  vi.unstubAllGlobals()
  vi.restoreAllMocks()
  document.cookie = 'XSRF-TOKEN=; max-age=0'
})

const text = () => view.element.textContent ?? ''
const sees = (words: string) => vi.waitFor(() => expect(text()).toContain(words))
const input = (name: string) => pick<HTMLInputElement>(view.element, `input[name="${name}"]`)
const submit = (selector = '.login') =>
  pick<HTMLFormElement>(view.element, selector).dispatchEvent(new Event('submit', { cancelable: true }))

describe('入口（設定・ログイン・ログアウト）', () => {
  it('未設定なら設定の画面。設定した後は、ログインしてもらう', async () => {
    const s = server('SETUP')
    view = mount(Root)
    await sees('最初の設定')
    expect(input('password').type).toBe('password')
    expect(document.activeElement).toBe(input('password'))
    type(input('password'), 'dummy-pass-only')
    type(input('confirm'), 'dummy-pass-only')
    submit()
    await sees('店長のログイン')
    expect(text()).toContain('設定しました')
    expect(input('password').value).toBe('')
    expect(s.posts[0]).toMatchObject({ path: '/api/setup', token: 'test-token' })
    expect(JSON.parse(s.posts[0].body)).toEqual({ password: 'dummy-pass-only', confirm: 'dummy-pass-only' })
  })

  it('違うパスワードは、理由を出して、欄を空にする', async () => {
    const s = server('LOGGED_OUT')
    s.wrong = true
    view = mount(Root)
    await sees('店長のログイン')
    expect(view.element.querySelector('[data-testid="open-form"]')).toBeNull()
    type(input('password'), 'dummy-wrong-only')
    submit()
    await sees('パスワードが違います')
    expect(input('password').value).toBe('')
    expect(text()).not.toContain('ログインが切れました')
  })

  it('ログインすると一覧の画面。ログアウトは確かめてから', async () => {
    const s = server('LOGGED_OUT')
    view = mount(Root)
    await sees('店長のログイン')
    type(input('password'), 'dummy-pass-only')
    submit()
    await sees('ログアウト')
    const button = () => pick<HTMLButtonElement>(view.element, '[data-testid="logout"]')
    const ask = vi.spyOn(window, 'confirm').mockReturnValue(false)
    button().click()
    expect(ask.mock.calls[0][0]).toContain('入り直せるのは店長だけです')
    expect(s.posts.map((p) => p.path)).not.toContain('/api/logout')
    ask.mockReturnValue(true)
    button().click()
    await sees('店長のログイン')
    expect(view.element.querySelector('[data-testid="open-form"]')).toBeNull()
  })

  it('途中で切れたら、打ちかけを残して上にログインを出し、入り直すと続けられる', async () => {
    const s = server('LOGGED_IN')
    view = mount(Root)
    await sees('ログアウト')
    pick<HTMLButtonElement>(view.element, '[data-testid="open-form"]').click()
    const phone = await vi.waitFor(() => input('phone'))
    type(input('name'), '花子（架空）')
    type(phone, '000-0000-0000')
    s.expired = true
    s.state = 'LOGGED_OUT'
    submit('form:not(.login)')
    await sees('ログインが切れました。打ちかけの内容は残っています')
    const behind = pick<HTMLElement>(view.element, '[inert]')
    expect(behind.contains(phone)).toBe(true)
    expect(text()).not.toContain('保存できたか分かりません')

    type(input('password'), 'dummy-pass-only')
    submit()
    await vi.waitFor(() => expect(view.element.querySelector('.overlay')).toBeNull())
    expect(phone.isConnected).toBe(true)
    expect(phone.value).toBe('000-0000-0000')
    expect(input('name').value).toBe('花子（架空）')
  })

  it('操作しなくても、画面に戻った時に、切れたことに気づく', async () => {
    const s = server('LOGGED_IN')
    view = mount(Root)
    await sees('ログアウト')
    s.state = 'LOGGED_OUT'
    window.dispatchEvent(new Event('focus'))
    await sees('ログインが切れました')
  })

  it('ログアウトに失敗したら、理由を出して今の画面のまま。登録は押せて、もう一度ログアウトできる', async () => {
    const s = server('LOGGED_IN')
    view = mount(Root)
    await sees('ログアウト')
    vi.spyOn(window, 'confirm').mockReturnValue(true)
    const button = () => pick<HTMLButtonElement>(view.element, '[data-testid="logout"]')
    s.down = true
    button().click()
    await sees('ログアウトできませんでした')
    pick<HTMLButtonElement>(view.element, '[data-testid="open-form"]').click()
    await vi.waitFor(() => input('phone'))
    s.down = false
    button().click()
    await sees('店長のログイン')
  })

  it('返事が遅い間にもう一度押しても、送るのは 1 回。ボタンは「確認中…」で押せない', async () => {
    const s = server('LOGGED_OUT')
    view = mount(Root)
    await sees('店長のログイン')
    // ログインの返事だけを、わざと止める
    const answer = vi.mocked(fetch).getMockImplementation()!
    let release = () => {}
    const held = new Promise<void>((resolve) => { release = resolve })
    vi.mocked(fetch).mockImplementation(async (path, init) => {
      if (path === '/api/login') await held
      return answer(path, init)
    })
    type(input('password'), 'dummy-pass-only')
    submit()
    submit()
    await vi.waitFor(() => expect(pick<HTMLButtonElement>(view.element, '.login button').textContent).toContain('確認中'))
    expect(pick<HTMLButtonElement>(view.element, '.login button').disabled).toBe(true)
    release()
    await sees('ログアウト')
    expect(s.posts.filter((p) => p.path === '/api/login')).toHaveLength(1)
  })

  it('つながらない時は、紙にメモするように伝えて、やり直せる', async () => {
    const s = server('LOGGED_IN')
    s.down = true
    view = mount(Root)
    await sees('紙にメモしてください')
    s.down = false
    pick<HTMLButtonElement>(view.element, 'button').click()
    await sees('ログアウト')
  })
})
