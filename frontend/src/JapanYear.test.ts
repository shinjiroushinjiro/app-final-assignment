import { afterEach, describe, expect, it, vi } from 'vitest'
import { formatPickup, formatReceived } from './text'

afterEach(() => vi.useRealTimers())

describe('年を付けるかは、日本時間の今年で決める', () => {
  // 世界の時刻ではまだ 2026 年、日本では 2027 年になった直後（CI は世界の時刻で動くので、違いが出る）
  it('日本で年が明けた直後は、前の年の日付に年を付ける', () => {
    vi.useFakeTimers()
    vi.setSystemTime(new Date('2026-12-31T16:00:00Z'))
    expect(formatPickup('2026-12-31', null)).toBe('2026/12/31')
    expect(formatReceived('2026-12-31T23:00:00')).toBe('2026年12月31日 23:00')
  })
})
