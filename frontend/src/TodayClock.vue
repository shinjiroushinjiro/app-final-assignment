<script setup lang="ts">
// 今日の日付・曜日・今の時刻（日本時間）。電話で受取日を聞きながら、今日を確かめられるように大きく出す。
import { onMounted, onUnmounted, ref } from 'vue'

const format = new Intl.DateTimeFormat('ja-JP', {
  timeZone: 'Asia/Tokyo', month: 'numeric', day: 'numeric', weekday: 'short', hour: '2-digit', minute: '2-digit',
})

/** 例: 12月11日（金）14:05 */
function now() {
  const parts = Object.fromEntries(format.formatToParts(new Date()).map((p) => [p.type, p.value]))
  return `${parts.month}月${parts.day}日（${parts.weekday}）${parts.hour}:${parts.minute}`
}

const text = ref(now())
let timer: ReturnType<typeof setInterval> | undefined
// 毎秒聞くが、画面が描き直されるのは、分が変わって文字が変わった時だけ
onMounted(() => { timer = setInterval(() => { text.value = now() }, 1000) })
onUnmounted(() => { clearInterval(timer) })
</script>

<template>
  <p
    class="clock"
    data-testid="clock"
  >
    {{ text }}
  </p>
</template>

<style scoped>
.clock { margin: 0 4px 6px auto; font-size: 1.5em; font-weight: bold; white-space: nowrap; }
</style>
