import { afterEach, describe, expect, it, vi } from 'vitest'
import { createApp } from 'vue'
import App from './App.vue'

const flush = () => new Promise((resolve) => setTimeout(resolve, 0))

async function showApp() {
  const element = document.createElement('div')
  document.body.appendChild(element)
  createApp(App).mount(element)
  await flush()
  return element.querySelector('[data-testid="status"]')!
}

describe('裏側の様子の表示', () => {
  afterEach(() => {
    vi.unstubAllGlobals()
    document.body.innerHTML = ''
  })

  it('裏側が答えたら、その文字を表示する', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response('動いています', { status: 200 })))
    const status = await showApp()
    expect(status.textContent).toBe('動いています')
    expect(status.className).toBe('ok')
  })

  it('裏側が断った（403 など）時は、内部の情報を出さず、つながらないと表示する', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response('secret detail', { status: 403 })))
    const status = await showApp()
    expect(status.textContent).toContain('つながりません')
    expect(status.textContent).not.toContain('secret')
    expect(status.className).toBe('error')
  })

  it('通信に失敗した時も、つながらないと表示する', async () => {
    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new Error('boom: internal')))
    const status = await showApp()
    expect(status.textContent).toContain('つながりません')
    expect(status.textContent).not.toContain('boom')
  })

  it('裏側が応答しない時のために、待つ時間に上限をつけて呼ぶ', async () => {
    const fetchMock = vi.fn().mockResolvedValue(new Response('動いています', { status: 200 }))
    vi.stubGlobal('fetch', fetchMock)
    await showApp()
    const options = fetchMock.mock.calls[0][1] as RequestInit
    expect(options.signal).toBeInstanceOf(AbortSignal)
  })

  it('状態の文は、読み上げに知らせる印（role="status"）の中にある', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response('動いています', { status: 200 })))
    const status = await showApp()
    expect(status.closest('[role="status"]')).not.toBeNull()
  })

  it('裏側の返事に HTML があっても、文字として表示する', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response('<img src=x onerror=alert(1)>', { status: 200 })))
    const status = await showApp()
    expect(status.querySelector('img')).toBeNull()
    expect(status.textContent).toBe('<img src=x onerror=alert(1)>')
  })
})
