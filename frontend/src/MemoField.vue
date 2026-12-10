<script setup lang="ts">
// ふだんのメモ。「書く」の時だけ下に記入欄が出る。
// 「なし」にして保存すると消えるので、先に知らせる（保存の前に「書く」へ戻せば、元に戻る）。
import { ref, watch } from 'vue'

const memo = defineModel<string>({ required: true })

const open = ref(memo.value !== '')
const erased = ref('') // 「なし」を選んで外した文

// 読み直しなどで中身が入ったら、開く（打っている途中で空にしても、閉じない）
watch(memo, (value) => {
  if (value !== '') open.value = true
})

function choose(event: Event) {
  if ((event.target as HTMLSelectElement).value === 'write') {
    open.value = true
    if (erased.value) memo.value = erased.value
    erased.value = ''
  } else {
    open.value = false
    erased.value = memo.value
    memo.value = ''
  }
}
</script>

<template>
  <label>
    <span class="label">メモ</span>
    <select
      :value="open ? 'write' : 'none'"
      name="memoSwitch"
      @change="choose"
    >
      <option value="none">なし</option>
      <option value="write">書く</option>
    </select>
  </label>
  <p
    v-if="!open && erased"
    class="warn"
    data-testid="memo-dropped"
  >
    保存すると、書いたメモは消えます
  </p>
  <label
    v-if="open"
    class="memo"
  >
    <span class="label">メモの内容（返事の方法、連絡の約束など）</span>
    <textarea
      v-model="memo"
      name="memo"
      rows="2"
      maxlength="500"
    />
  </label>
</template>

<style scoped>
.label { display: block; margin-bottom: 4px; font-size: 0.85em; color: var(--sub); }
.warn { grid-column: 1 / -1; margin: 0; font-size: 0.85em; font-weight: bold; color: var(--unpaid-text); }
.memo { grid-column: 1 / -1; }
textarea { width: 100%; padding: 8px 10px; border: 1px solid var(--line); border-radius: 12px; background: #fefffd; font: inherit; color: inherit; resize: vertical; }
</style>
