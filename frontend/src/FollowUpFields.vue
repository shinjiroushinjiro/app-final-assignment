<script setup lang="ts">
// 「こちらから電話」の欄（登録と編集で同じ）。「電話する」の時だけ、右の空いた所にメモの欄が出る。
// 「電話しない」に戻しても、書いたメモは消さない。相談中にするのは、欄ではなく「相談中で登録・保存」のボタン。
const callRequested = defineModel<boolean>('callRequested', { required: true })
const callMemo = defineModel<string>('callMemo', { required: true })
</script>

<template>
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
  <!-- メモは「こちらから電話」の右の空いた所に出す（横いっぱいにすると、下の「メモ」との間が大きく空く） -->
  <label v-if="callRequested">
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
textarea { width: 100%; padding: 8px 10px; border: 1px solid var(--line); border-radius: 12px; background: #fefffd; font: inherit; color: inherit; resize: vertical; }
</style>
