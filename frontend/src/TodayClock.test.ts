import { afterEach, describe, expect, it, vi } from 'vitest'
import { createApp, nextTick } from 'vue'
import TodayClock from './TodayClock.vue'

describe('今日の日付と時刻', () => {
  afterEach(() => { vi.useRealTimers() })

  it('日本時間の日付・曜日・時刻を出し、分と日が変わると進む', async () => {
    vi.useFakeTimers()
    vi.setSystemTime(new Date('2026-12-11T23:59:30+09:00'))
    const host = document.createElement('div')
    const app = createApp(TodayClock)
    app.mount(host)
    expect(host.textContent?.trim()).toBe('12月11日（金）23:59')

    vi.advanceTimersByTime(30_000)
    await nextTick()
    expect(host.textContent?.trim()).toBe('12月12日（土）00:00')
    app.unmount()
    expect(vi.getTimerCount()).toBe(0)
  })
})
