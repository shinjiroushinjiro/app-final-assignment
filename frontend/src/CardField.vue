<script setup lang="ts">
// メッセージカードの欄。空は「カードなし」（最初はこれ）。欄を押すと、下に「カードなし」の選択肢が出る。
import { computed, ref } from 'vue'

const NONE = 'カードなし'

const props = defineProps<{ modelValue: string }>()
const emit = defineEmits<{ 'update:modelValue': [value: string] }>()

const focused = ref(false)
const erased = ref('') // 「カードなし」を押して消した文面（もう一度押すと戻す）

const shown = computed(() => (focused.value ? props.modelValue : props.modelValue || NONE))

function onInput(event: Event) {
  erased.value = ''
  emit('update:modelValue', (event.target as HTMLInputElement).value)
}

function toggle() {
  if (props.modelValue) {
    erased.value = props.modelValue
    emit('update:modelValue', '')
  } else if (erased.value) {
    emit('update:modelValue', erased.value)
    erased.value = ''
  }
}

/** 欄と選択肢の外へ移ったら、閉じる。 */
function onFocusOut(event: FocusEvent) {
  const box = event.currentTarget as HTMLElement
  if (event.relatedTarget instanceof Node && box.contains(event.relatedTarget)) return
  focused.value = false
  // 「カードなし」と打った場合も、文面ではなく、カードなしにする
  if (props.modelValue.trim() === NONE) emit('update:modelValue', '')
}
</script>

<template>
  <div
    class="card-field"
    @focusin="focused = true"
    @focusout="onFocusOut"
  >
    <label>
      <span>メッセージカード</span>
      <input
        :value="shown"
        name="cardMessage"
        maxlength="100"
        autocomplete="off"
        placeholder="文面を入力"
        @input="onInput"
      >
    </label>
    <!-- 場所は先に空けておく（重ねると、下の「保存」が隠れる） -->
    <div class="options">
      <template v-if="focused">
        <!-- mousedown を止めて、欄からカーソルが外れて選択肢が消えるのを防ぐ -->
        <button
          type="button"
          data-testid="no-card"
          :aria-pressed="modelValue === ''"
          @mousedown.prevent
          @click="toggle"
        >
          {{ modelValue === '' ? `✓ ${NONE}` : NONE }}
        </button>
        <span
          v-if="modelValue === '' && erased"
          class="note"
        >もう一度で戻ります</span>
      </template>
    </div>
  </div>
</template>

<style scoped>
label > span { display: block; margin-bottom: 4px; font-size: 0.85em; color: var(--sub); }
.options { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; min-height: 48px; margin-top: 4px; font-size: 0.9em; }
button[aria-pressed="true"] { background: var(--soft); border-color: var(--main); font-weight: bold; }
</style>
