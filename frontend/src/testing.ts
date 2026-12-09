// 試験の道具（画面の部品を、実際の DOM に出して、人の操作をまねる）。画面の本体からは使わない。
import { createApp, h, type Component } from 'vue'

export function mount(component: Component, props: Record<string, unknown> = {}) {
  const element = document.createElement('div')
  document.body.appendChild(element)
  const app = createApp({ render: () => h(component, props) })
  app.mount(element)
  return { element, unmount: () => { app.unmount(); element.remove() } }
}

export function pick<T extends Element>(root: ParentNode, selector: string): T {
  const found = root.querySelector<T>(selector)
  if (!found) throw new Error(`見つかりません: ${selector}`)
  return found
}

/** 入力欄に文字を打つ（v-model に届くよう、input の知らせを出す）。 */
export function type(input: HTMLInputElement, text: string) {
  input.value = text
  input.dispatchEvent(new Event('input', { bubbles: true }))
}

/** 入力欄から、別の所へ移った（change の知らせ）。 */
export function leave(input: HTMLInputElement) {
  input.dispatchEvent(new Event('change', { bubbles: true }))
}

/** キーを押す。変換中の Enter をまねる時は composing を true にする。押した結果、初期の動き（送信など）が止められたかを返す。 */
export function press(target: Element, key: string, composing = false): boolean {
  const event = new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true, isComposing: composing })
  target.dispatchEvent(event)
  return event.defaultPrevented
}
