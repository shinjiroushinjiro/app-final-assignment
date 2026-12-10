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
  // 貼り付けた改行は、空白にする（裏側は改行を断る）
  emit('update:modelValue', (event.target as HTMLTextAreaElement).value.replace(/[\r\n]+/g, ' '))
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
      <textarea
        :value="shown"
        class="grow"
        name="cardMessage"
        rows="1"
        maxlength="100"
        autocomplete="off"
        placeholder="文面を入力"
        data-enter="next"
        @input="onInput"
      />
    </label>
    <!-- すき間を空けないよう、欄にいる間だけ下に重ねて出す -->
    <div
      v-if="focused"
      class="options"
    >
      <template v-if="focused">
        <!-- mousedown を止めて、欄からカーソルが外れて選択肢が消えるのを防ぐ -->
        <button
          type="button"
          data-testid="no-card"
          :aria-pressed="modelValue === ''"
          @mousedown.prevent
          @click="toggle"
        >
          {{ NONE }}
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
.card-field { position: relative; }
.options { position: absolute; z-index: 4; top: 100%; left: 0; display: flex; flex-wrap: wrap; align-items: center; gap: 8px; padding: 6px 8px; background: var(--panel); border: 1px solid var(--button-line); border-radius: 12px; box-shadow: 0 6px 18px rgb(0 0 0 / 14%); font-size: 0.9em; }
button[aria-pressed="true"] { background: var(--soft); border-color: var(--main); font-weight: bold; }
</style>
