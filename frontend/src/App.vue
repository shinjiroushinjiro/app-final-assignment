<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ApiError, fetchInquiries, MESSAGE_FAILED, type Inquiry } from './api'
import InquiryForm from './InquiryForm.vue'
import InquiryList from './InquiryList.vue'

const items = ref<Inquiry[]>([])
const loading = ref(true)
const listError = ref('')
const formOpen = ref(false)

async function load() {
  loading.value = true
  listError.value = ''
  try {
    items.value = await fetchInquiries()
  } catch (e) {
    // 理由は短い日本語だけ。内部の情報は出さない
    listError.value = e instanceof ApiError ? e.message : MESSAGE_FAILED
  } finally {
    loading.value = false
  }
}

onMounted(load)

/** 登録できたら、返ってきた 1 件を先頭（新しい順）に足して、入力欄を閉じる。 */
function onSaved(inquiry: Inquiry) {
  items.value = [inquiry, ...items.value]
  listError.value = ''
  formOpen.value = false
}
</script>

<template>
  <div class="wrap">
    <div class="brand">
      <svg
        viewBox="0 0 32 32"
        aria-hidden="true"
      >
        <path
          d="M16 17v13M16 26c-5 0-8-3-9-6 5 0 8 2 9 6z"
          fill="#9dbf8f"
          stroke="#7fa573"
          stroke-width="1.5"
        />
        <path
          d="M9 5l4 4 3-6 3 6 4-4v6a7 7 0 0 1-14 0z"
          fill="#f2b8c0"
        />
      </svg>
      <h1>架空フラワー こもれび<span class="note">（架空の店）</span></h1>
    </div>

    <main>
      <div class="actions">
        <button
          v-if="!formOpen"
          type="button"
          class="primary"
          data-testid="open-form"
          @click="formOpen = true"
        >
          ＋ 登録
        </button>
      </div>

      <InquiryForm
        v-if="formOpen"
        @saved="onSaved"
        @cancel="formOpen = false"
      />

      <InquiryList
        :items="items"
        :loading="loading"
        :error="listError"
      />
    </main>
  </div>
</template>

<style scoped>
.wrap { max-width: 1100px; margin: 0 auto; padding: 12px; }
.brand { display: flex; align-items: center; gap: 10px; background: var(--head); border: 1px solid var(--line); border-radius: 18px; padding: 10px 18px; margin-bottom: 12px; }
.brand svg { width: 34px; height: 34px; flex: none; }
.brand h1 { margin: 0; font-size: 1.15em; }
.actions { display: flex; justify-content: flex-end; min-height: 42px; }
</style>
