<script setup lang="ts">
import { onMounted, ref } from 'vue'

// 裏側の様子。確認中 → 動いている／つながらない
const state = ref<'checking' | 'ok' | 'error'>('checking')
const message = ref('確認しています…')

onMounted(async () => {
  try {
    // 裏側が応答しない時は、5 秒で打ち切る（「確認しています」のまま止まらないように）
    const response = await fetch('/api/health', { signal: AbortSignal.timeout(5000) })
    if (!response.ok) throw new Error('not ok')
    // 裏側の返事は文字として表示する（HTML としては扱わない）
    message.value = await response.text()
    state.value = 'ok'
  } catch {
    // 失敗の理由（内部の情報）は画面に出さない
    message.value = 'つながりません。裏側が起動しているか、確かめてください。'
    state.value = 'error'
  }
})
</script>

<template>
  <main>
    <h1>問い合わせ管理（架空の花屋）</h1>
    <p role="status">
      裏側の様子:
      <strong
        :class="state"
        data-testid="status"
      >{{ message }}</strong>
    </p>
  </main>
</template>

<style scoped>
main { max-width: 40rem; margin: 2rem auto; padding: 0 1rem; font-size: 1.125rem; }
.ok { color: #2e6b3a; }
.error { color: #a32626; }
</style>
