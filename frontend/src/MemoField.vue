<script setup lang="ts">
// ふだんのメモ。「なし」を押すと、すぐ下に記入欄が出て打てる。「メモをやめる」は欄を閉じるだけで、
// 打った文は消さない（間違って押しても困らないように）。消したい時は、文を消す。
import { nextTick, ref, watch } from 'vue'

const memo = defineModel<string>({ required: true })

const open = ref(memo.value !== '')
const area = ref<HTMLTextAreaElement | null>(null)

// 読み直しなどで中身が入ったら、開く
watch(memo, (value, before) => {
  if (value !== '' && before === '') open.value = true
})

function toggle() {
  open.value = !open.value
  if (open.value) void nextTick(() => area.value?.focus())
}
</script>

<template>
  <div>
    <span class="label">メモ</span>
    <button
      type="button"
      data-testid="write-memo"
      :data-enter="open ? undefined : 'stop'"
      :aria-expanded="open"
      @click="toggle"
    >
      {{ open ? 'メモをやめる' : memo ? 'メモを開く（中身は残っています）' : 'なし（押すと書けます）' }}
    </button>
  </div>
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
</template>

<style scoped>
.label { display: block; margin-bottom: 4px; font-size: 0.85em; color: var(--sub); }
.memo { grid-column: 1 / -1; }
textarea { width: 100%; padding: 8px 10px; border: 1px solid var(--line); border-radius: 12px; background: #fefffd; font: inherit; color: inherit; resize: vertical; }
</style>
