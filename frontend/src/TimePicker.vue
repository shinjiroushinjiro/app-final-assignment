<script setup lang="ts">
// 受取の時刻。1 つの窓口で、時間帯を選ぶか、細かい時刻を打つ（要件定義書 6 章）。値は「午前中」か「17:00」の形。
import { computed, nextTick, onMounted, onUnmounted, ref } from 'vue'

const model = defineModel<string>({ required: true })

const AM = ['午前中', '9〜10時', '10〜11時', '11〜12時']
const PM = ['午後中', '13〜14時', '14〜15時', '15〜16時', '16〜17時', '17〜18時', '18時以降']

const open = ref(false) // 時間帯の一覧
const typing = ref(false) // 細かい時刻を打っている間
const root = ref<HTMLElement | null>(null)
const slotButton = ref<HTMLButtonElement | null>(null)
const timeInput = ref<HTMLInputElement | null>(null)

const exact = computed(() => /^\d{2}:\d{2}$/.test(model.value))
const label = computed(() => {
  if (exact.value) return `${model.value}（時刻指定）`
  return model.value || '時刻を選ぶ ▼'
})

function choose(slot: string) {
  model.value = model.value === slot ? '' : slot
  open.value = false
  void nextTick(() => slotButton.value?.focus())
}

/** 時刻指定。もう一度押すと取り消し。 */
function toggleExact() {
  open.value = false
  if (typing.value || exact.value) {
    typing.value = false
    model.value = ''
    return
  }
  model.value = ''
  typing.value = true
  void nextTick(() => timeInput.value?.focus())
}

function onTime(event: Event) {
  model.value = (event.target as HTMLInputElement).value
}

/** Enter で決定して表示に戻す。Esc は、開いているものだけを閉じる（入力欄ごと閉じない）。 */
function onKey(event: KeyboardEvent) {
  if (event.key === 'Enter' && event.target === timeInput.value) {
    event.preventDefault()
    event.stopPropagation()
    if (!timeInput.value?.value) return // 打ちかけは、そのまま続ける
    typing.value = false
    void nextTick(() => slotButton.value?.focus())
  } else if (event.key === 'Escape' && (open.value || typing.value)) {
    event.preventDefault()
    event.stopPropagation()
    open.value = false
    typing.value = false
    void nextTick(() => slotButton.value?.focus())
  }
}

function onOutside(event: MouseEvent) {
  if (!root.value?.contains(event.target as Node)) open.value = false
}
onMounted(() => document.addEventListener('click', onOutside))
onUnmounted(() => document.removeEventListener('click', onOutside))
</script>

<template>
  <div
    ref="root"
    class="timebox"
    @keydown="onKey"
  >
    <span class="caption">受取の時刻</span>
    <div class="line">
      <input
        v-if="typing"
        ref="timeInput"
        type="time"
        name="pickupTime"
        aria-label="受取の時刻（細かく指定）"
        :value="model"
        @input="onTime"
      >
      <button
        v-else
        ref="slotButton"
        type="button"
        data-testid="slot"
        :aria-expanded="open"
        @click="open = !open"
      >
        {{ label }}
      </button>
      <button
        type="button"
        data-testid="exact"
        :aria-pressed="typing || exact"
        title="細かく指定（もう一度押すと取り消し）"
        @click="toggleExact"
      >
        時刻指定
      </button>
    </div>
    <div
      v-if="open"
      class="slots"
      data-testid="slots"
    >
      <div class="am">
        <button
          v-for="slot in AM"
          :key="slot"
          type="button"
          :data-slot="slot"
          :aria-pressed="model === slot"
          @click="choose(slot)"
        >
          {{ slot }}
        </button>
      </div>
      <div class="pm">
        <button
          v-for="slot in PM"
          :key="slot"
          type="button"
          :data-slot="slot"
          :aria-pressed="model === slot"
          @click="choose(slot)"
        >
          {{ slot }}
        </button>
      </div>
    </div>
  </div>
</template>

<style scoped>
.timebox { position: relative; }
.caption { display: block; margin-bottom: 4px; font-size: 0.85em; color: var(--sub); }
.line { display: flex; gap: 6px; }
.line > :first-child { flex: 1; }
.slots { position: absolute; z-index: 5; top: 100%; right: 0; display: grid; grid-template-columns: 8em 16em; gap: 8px 14px; align-items: start; padding: 12px; background: var(--panel); border: 2px solid var(--main); border-radius: 10px; box-shadow: 0 6px 18px rgba(0, 0, 0, 0.18); }
.am { display: flex; flex-direction: column; gap: 6px; }
.pm { display: grid; grid-template-columns: 1fr 1fr; gap: 6px; }
.pm button:first-child { grid-column: 1 / -1; }
.am button:first-child, .pm button:first-child { font-weight: bold; }
@media (max-width: 700px) {
  .slots { left: 0; grid-template-columns: 1fr 1.8fr; }
  .slots button { padding: 6px 4px; font-size: 0.9em; }
}
button[aria-pressed="true"] { background: var(--main); border-color: var(--main); color: #fff; }
</style>
