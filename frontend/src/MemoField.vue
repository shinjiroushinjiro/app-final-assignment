<script setup lang="ts">
// ふだんのメモ。「なし」を押すと、すぐ下に記入欄が出て、打てる。文を全部消せば、メモなしになる。
import { nextTick, ref, watch } from 'vue'

const memo = defineModel<string>({ required: true })

const open = ref(memo.value !== '')
const area = ref<HTMLTextAreaElement | null>(null)

// 読み直しなどで中身が入ったら、開く（打っている途中で空にしても、閉じない）
watch(memo, (value) => {
  if (value !== '') open.value = true
})

function write() {
  open.value = true
  void nextTick(() => area.value?.focus())
}
</script>

<template>
  <label
    v-if="open"
    class="memo"
  >
    <span class="label">メモの内容（返事の方法、連絡の約束など）</span>
    <textarea
      ref="area"
      v-model="memo"
      name="memo"
      rows="2"
      maxlength="500"
    />
  </label>
  <div v-else>
    <span class="label">メモ</span>
    <button
      type="button"
      data-testid="write-memo"
      @click="write"
    >
      なし（押すと書けます）
    </button>
  </div>
</template>

<style scoped>
.label { display: block; margin-bottom: 4px; font-size: 0.85em; color: var(--sub); }
.memo { grid-column: 1 / -1; }
textarea { width: 100%; padding: 8px 10px; border: 1px solid var(--line); border-radius: 12px; background: #fefffd; font: inherit; color: inherit; resize: vertical; }
</style>
