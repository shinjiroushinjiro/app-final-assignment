import { describe, expect, it } from 'vitest'
import { formatReceived, toHalfWidth } from './text'

describe('全角を半角に直す', () => {
  it('全角の数字とハイフンを、半角にする', () => {
    expect(toHalfWidth('０９０－１２３４－５６７８')).toBe('090-1234-5678')
  })

  it('かな入力で出やすい「ー」も、ハイフンにする', () => {
    expect(toHalfWidth('０９０ー０００')).toBe('090-000')
  })

  it('半角は、そのまま', () => {
    expect(toHalfWidth('090-1234-5678')).toBe('090-1234-5678')
  })
})

describe('受けた日時の見せ方', () => {
  it('今年なら、年を付けない', () => {
    expect(formatReceived('2026-12-09T21:30:00', 2026)).toBe('12月9日 21:30')
  })

  it('今年でなければ、年を付ける', () => {
    expect(formatReceived('2025-01-05T08:05:00', 2026)).toBe('2025年1月5日 08:05')
  })

  it('時差の変換をしない（文字のまま切り出す）', () => {
    // 日本時間の 0 時台が、見る人の PC の時計で前の日にならないこと
    expect(formatReceived('2026-12-09T00:10:00', 2026)).toBe('12月9日 00:10')
  })

  it('形が違う文字は、そのまま返す', () => {
    expect(formatReceived('そのうち')).toBe('そのうち')
  })
})
