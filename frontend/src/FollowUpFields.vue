<script setup lang="ts">
// 「相談」と「こちらから電話」の欄（登録と編集で同じ）。「電話する」の時だけ、下にメモの欄が出る。
// 「電話しない」に戻しても、書いたメモは消さない。
const consulting = defineModel<boolean>('consulting', { required: true })
const callRequested = defineModel<boolean>('callRequested', { required: true })
const callMemo = defineModel<string>('callMemo', { required: true })
</script>

<template>
  <label>
    <span class="label">相談</span>
    <select
      v-model="consulting"
      name="consulting"
      :class="{ consult: consulting }"
    >
      <option :value="false">しない</option>
      <option :value="true">する</option>
    </select>
  </label>
  <label>
    <span class="label">こちらから電話</span>
    <select
      v-model="callRequested"
      name="callRequested"
    >
      <option :value="false">電話しない</option>
      <option :value="true">電話する</option>
    </select>
  </label>
  <label
    v-if="callRequested"
    class="memo"
  >
    <span class="label">こちらから電話するメモ（空でもよい）</span>
    <textarea
      v-model="callMemo"
      name="callMemo"
      rows="2"
      maxlength="500"
      placeholder="例: 在庫を確かめて折り返す"
    />
  </label>
</template>

<style scoped>
.label { display: block; margin-bottom: 4px; font-size: 0.85em; color: var(--sub); }
.consult { background: var(--consult); font-weight: bold; }
.memo { grid-column: 1 / -1; }
textarea { width: 100%; padding: 8px 10px; border: 1px solid var(--line); border-radius: 12px; background: #fefffd; font: inherit; color: inherit; resize: vertical; }
</style>
