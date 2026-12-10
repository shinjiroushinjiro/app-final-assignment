<script setup lang="ts">
// 左上の「使う人」と、名前の管理（追加・編集・削除）。開き直すと、店長に戻る。
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import {
  addStaff, ApiError, deleteStaff, fetchStaff, MESSAGE_FAILED, renameStaff, UncertainError, type Staff,
} from './api'

const MAX = 5

const emit = defineEmits<{ select: [staff: Staff | null] }>()

const list = ref<Staff[]>([])
const selectedId = ref<number | null>(null)
const open = ref(false)
const busy = ref(false)
const message = ref('')
const newName = ref('')
const editingId = ref<number | null>(null)
const editName = ref('')
const manageButton = ref<HTMLButtonElement | null>(null)
const panel = ref<HTMLElement | null>(null)

const selected = computed(() => list.value.find((s) => s.id === selectedId.value) ?? null)
watch(selected, (staff) => emit('select', staff), { immediate: true })

/** 一覧を入れ替える。選んでいた人がいなくなっていたら、店長に戻す。 */
function apply(fresh: Staff[]) {
  list.value = fresh
  if (!fresh.some((s) => s.id === selectedId.value)) selectedId.value = fresh.find((s) => s.manager)?.id ?? null
}

async function load() {
  try {
    apply(await fetchStaff())
  } catch (e) {
    if (open.value) message.value = e instanceof ApiError ? e.message : MESSAGE_FAILED
  }
}

onMounted(load)
defineExpose({ load })

/** 書き換えて、返ってきた一覧に入れ替える。失敗したら理由を出して、読み直す。 */
async function change(write: () => Promise<Staff[]>): Promise<boolean> {
  if (busy.value) return false
  busy.value = true
  message.value = ''
  try {
    apply(await write())
    return true
  } catch (e) {
    message.value = e instanceof UncertainError
      ? 'できたか分かりません。名前の一覧を確かめてください。'
      : e instanceof ApiError ? e.message : MESSAGE_FAILED
    await fetchStaff().then(apply).catch(() => {})
    return false
  } finally {
    busy.value = false
  }
}

async function add() {
  const sent = newName.value
  // 返事を待つ間に打ち足した文字は、消さない
  if (await change(() => addStaff(sent)) && newName.value === sent) newName.value = ''
}

function startEdit(staff: Staff) {
  editingId.value = staff.id
  editName.value = staff.name
  message.value = ''
  void nextTick(() => panel.value?.querySelector<HTMLInputElement>('input[name="rename"]')?.focus())
}

async function rename() {
  const id = editingId.value
  if (id === null) return
  if (await change(() => renameStaff(id, editName.value)) && editingId.value === id) editingId.value = null
}

async function remove(staff: Staff) {
  if (!window.confirm(`「${staff.name}」を削除しますか？\n（前の記録の「受けた人」は残ります）`)) return
  await change(() => deleteStaff(staff.id))
}

function toggle() {
  if (open.value) {
    close()
    return
  }
  open.value = true
  message.value = ''
  newName.value = ''
  editingId.value = null
  void load()
}

function close() {
  open.value = false
  void nextTick(() => manageButton.value?.focus())
}

function onKey(event: KeyboardEvent) {
  // 漢字の変換中の Esc は、変換のためのもの
  if (event.key !== 'Escape' || event.isComposing || event.keyCode === 229) return
  event.preventDefault()
  close()
}
</script>

<template>
  <div class="picker">
    <label>
      使う人:
      <select
        v-model="selectedId"
        name="staff"
        @focus="load"
      >
        <option
          v-for="staff in list"
          :key="staff.id"
          :value="staff.id"
        >
          {{ staff.name }}{{ staff.manager ? '（店長）' : '' }}
        </option>
      </select>
    </label>
    <button
      ref="manageButton"
      type="button"
      class="manage pc-only"
      data-testid="manage-staff"
      :aria-expanded="open"
      @click="toggle"
    >
      名前の管理
    </button>

    <section
      v-if="open"
      ref="panel"
      class="panel"
      aria-label="名前の管理"
      @keydown="onKey"
    >
      <ul>
        <li
          v-for="staff in list"
          :key="staff.id"
        >
          <form
            v-if="editingId === staff.id"
            @submit.prevent="rename"
          >
            <input
              v-model="editName"
              name="rename"
              maxlength="40"
              aria-label="新しい名前"
              autocomplete="off"
            >
            <button
              type="submit"
              class="primary"
              :disabled="busy"
            >
              保存
            </button>
            <button
              type="button"
              @click="editingId = null"
            >
              やめる
            </button>
          </form>
          <template v-else>
            <span class="name">{{ staff.name }}{{ staff.manager ? '（店長）' : '' }}</span>
            <button
              type="button"
              :disabled="busy"
              :aria-label="`${staff.name}の名前を編集`"
              @click="startEdit(staff)"
            >
              編集
            </button>
            <button
              v-if="!staff.manager"
              type="button"
              :disabled="busy"
              :aria-label="`${staff.name}を削除`"
              @click="remove(staff)"
            >
              削除
            </button>
          </template>
        </li>
      </ul>

      <form
        v-if="list.length < MAX"
        class="add"
        @submit.prevent="add"
      >
        <input
          v-model="newName"
          name="new-staff"
          maxlength="40"
          aria-label="足す名前"
          placeholder="足す名前（架空）"
          autocomplete="off"
        >
        <button
          type="submit"
          :disabled="busy"
        >
          追加
        </button>
      </form>
      <p
        v-else
        class="note"
      >
        {{ MAX }} 人までです。足すには、どれかを削除してください。
      </p>

      <p
        v-if="message"
        class="error"
        role="alert"
      >
        {{ message }}
      </p>
      <button
        type="button"
        class="close"
        @click="close"
      >
        閉じる
      </button>
    </section>
  </div>
</template>

<style scoped>
/* 中の部品を帯に直接並べて、「名前の管理」だけを右（ログアウトの隣）に寄せる */
.picker { display: contents; }
.manage { order: 1; margin-left: auto; }
label { display: flex; align-items: center; gap: 6px; white-space: nowrap; }
select { width: auto; max-width: 14em; }
.panel { position: absolute; top: calc(100% + 6px); right: 12px; z-index: 50; width: min(420px, calc(100% - 24px)); padding: 14px; background: var(--panel); border: 1px solid var(--button-line); border-radius: 14px; box-shadow: 0 6px 20px rgb(0 0 0 / 12%); }
ul { margin: 0 0 12px; padding: 0; list-style: none; }
li { display: flex; align-items: center; gap: 8px; padding: 6px 0; border-bottom: 1px solid var(--line); }
li form, .add { display: flex; gap: 8px; width: 100%; }
.name { margin-right: auto; overflow-wrap: anywhere; }
input { min-width: 0; }
button { white-space: nowrap; }
.error { margin: 10px 0 0; }
.close { display: block; margin: 12px 0 0 auto; }
</style>
