<script setup lang="ts">
// 問い合わせの入力欄ひとそろい（登録と編集で同じ並び）。値は、親が持つ入れ物をそのまま書き換える。
// candidates の差し込み口は電話番号の欄の下、既定の差し込み口はいちばん下。
import { computed, ref } from 'vue'
import type { InquiryInput } from './api'
import CardField from './CardField.vue'
import FollowUpFields from './FollowUpFields.vue'
import MemoField from './MemoField.vue'
import TimePicker from './TimePicker.vue'
import {
  countDigits, formatPhone, METHOD_LABELS, PHONE_DIGITS_MAX, todayInJapan, toHalfWidth, WAY_LABELS,
} from './text'

const values = defineModel<InquiryInput>('values', { required: true })
defineProps<{ disabled?: boolean; phoneRequiredOnly?: boolean }>()
const emit = defineEmits<{ typed: [field: 'name' | 'phone'] }>()

const dateInput = ref<HTMLInputElement | null>(null)
const past = computed(() => values.value.pickupDate !== '' && values.value.pickupDate < todayInJapan())
// 来店に変えると、打った（保存してあった）お届け先は残らないので、先に知らせる
const addressDropped = computed(() => values.value.receiveWay !== 'DELIVERY'
  && [values.value.postalCode, values.value.prefecture, values.value.city, values.value.building].some((v) => v !== ''))

/** 貼り付けた改行は、空白にする（裏側は改行を断る）。 */
function oneLine() {
  values.value.requestDetail = values.value.requestDetail.replace(/[\r\n]+/g, ' ')
}

// 打っている時に気づけるように（断るのは裏側）
const badStart = computed(() => {
  const digits = toHalfWidth(values.value.phone).replace(/-/g, '').trim()
  return digits !== '' && !digits.startsWith('0')
})

function fixPhone() {
  values.value.phone = formatPhone(values.value.phone)
}

/** 打つたびにハイフンを入れる。12 けた目は受け付けない（貼り付けた長い番号は削らず、そのまま見せて裏側が断る）。 */
function onPhone(event: Event) {
  if ((event as InputEvent).isComposing) return // 日本語入力の変換中は、触らない
  const input = event.target as HTMLInputElement
  const typed = input.value
  const digits = countDigits(typed)
  if (digits > PHONE_DIGITS_MAX && digits - countDigits(values.value.phone) === 1) {
    input.value = values.value.phone
    return
  }
  // 途中を直している時は、カーソルが飛ばないように、打ったままにする
  const atEnd = input.selectionStart === null || input.selectionStart === typed.length
  values.value.phone = atEnd ? formatPhone(typed) : typed
  input.value = values.value.phone
  emit('typed', 'phone')
}

function fixPostal() {
  values.value.postalCode = toHalfWidth(values.value.postalCode)
}

/** 送る前の直しと確かめ。受取日が打ちかけなら、その欄に移って false。 */
function prepare(): boolean {
  // ここではハイフンを足さない（触っていない、前の記録の番号の形を勝手に変えない）。足すのは、打った時
  values.value.phone = toHalfWidth(values.value.phone)
  fixPostal()
  // 日付が打ちかけだと、値は空になる。そのまま送ると、日付が黙って消える
  if (dateInput.value?.validity.badInput) {
    dateInput.value.focus()
    return false
  }
  return true
}
defineExpose({ prepare })
</script>

<template>
  <!-- 保存中は打てないようにする（返事が来ると欄が閉じ、その間に打った文字が消えるため） -->
  <fieldset
    class="grid"
    :disabled="disabled"
  >
    <label>
      <span>{{ phoneRequiredOnly ? 'お名前（なくてもよい）' : 'お名前' }}</span>
      <input
        v-model="values.name"
        name="name"
        maxlength="10"
        @input="emit('typed', 'name')"
      >
    </label>
    <!-- candidates は、この欄のすぐ下に重ねて出す（下の欄は動かさず、すき間も空けない） -->
    <div class="phone-cell">
      <label>
        <span>電話番号（必ず）</span>
        <input
          :value="values.phone"
          name="phone"
          maxlength="20"
          inputmode="tel"
          placeholder="090-0000-0000"
          @input="onPhone"
          @compositionend="onPhone"
          @change="fixPhone"
        >
        <span
          v-if="badStart"
          class="warn"
          data-testid="phone-start"
        >電話番号は 0 で始まります（このままでは保存できません）</span>
      </label>
      <slot name="candidates" />
    </div>
    <label>
      <span>用件（花束・アレンジなど）</span>
      <textarea
        v-model="values.requestDetail"
        class="grow"
        name="requestDetail"
        rows="1"
        maxlength="100"
        data-enter="next"
        @input="oneLine"
      />
    </label>
    <!-- 並びは、電話で聞くまとまりごと: お客様と用件 → 受け取り → お金 → カード・連絡・メモ -->
    <label>
      <span>受取日</span>
      <input
        ref="dateInput"
        v-model="values.pickupDate"
        name="pickupDate"
        type="date"
      >
      <span
        v-if="past"
        class="warn"
        data-testid="past"
      >受取日が過ぎています（保存はできます）</span>
    </label>
    <TimePicker v-model="values.pickupTime" />
    <label>
      <span>受け取り方</span>
      <select
        v-model="values.receiveWay"
        name="receiveWay"
      >
        <option value="">未記入</option>
        <option
          v-for="(text, code) in WAY_LABELS"
          :key="code"
          :value="code"
        >{{ text }}</option>
      </select>
    </label>

    <!-- 配達の時だけ。ひとまとまりと分かるように、線で囲む -->
    <div
      v-if="values.receiveWay === 'DELIVERY'"
      class="address"
      data-testid="address"
    >
      <span class="caption">お届け先</span>
      <label>
        <span>郵便番号（なくてもよい）</span>
        <input
          v-model="values.postalCode"
          name="postalCode"
          maxlength="8"
          inputmode="numeric"
          @change="fixPostal"
        >
      </label>
      <label>
        <span>都道府県</span>
        <input
          v-model="values.prefecture"
          name="prefecture"
          maxlength="10"
        >
      </label>
      <label>
        <span>市区町村と番地</span>
        <input
          v-model="values.city"
          name="city"
          maxlength="100"
        >
      </label>
      <label>
        <span>建物名（なくてもよい）</span>
        <input
          v-model="values.building"
          name="building"
          maxlength="100"
        >
      </label>
    </div>
    <p
      v-if="addressDropped"
      class="warn wide"
      data-testid="address-dropped"
    >
      「配達」でない時は、打ったお届け先は保存されません
    </p>

    <label>
      <span>予算（税込）</span>
      <input
        v-model="values.budget"
        name="budget"
        maxlength="20"
      >
    </label>
    <label>
      <span>支払い方法</span>
      <select
        v-model="values.paymentMethod"
        name="paymentMethod"
      >
        <option value="">未記入</option>
        <option
          v-for="(text, code) in METHOD_LABELS"
          :key="code"
          :value="code"
        >{{ text }}</option>
      </select>
    </label>
    <label>
      <span>支払い</span>
      <select
        v-model="values.paid"
        name="paid"
      >
        <option :value="false">まだ</option>
        <option :value="true">済み</option>
      </select>
    </label>
    <CardField v-model="values.cardMessage" />
    <FollowUpFields
      v-model:call-requested="values.callRequested"
      v-model:call-memo="values.callMemo"
    />
    <MemoField v-model="values.memo" />
    <slot />
  </fieldset>
</template>

<style scoped>
/* 行の間は、左右の欄の間と同じ幅にそろえる */
.grid { display: grid; grid-template-columns: repeat(3, 1fr); gap: 10px 14px; border: 0; margin: 0; padding: 0; min-width: 0; }
.phone-cell { position: relative; }
label > span:first-child { display: block; margin-bottom: 4px; font-size: 0.85em; color: var(--sub); }
.warn { display: block; margin-top: 4px; font-size: 0.85em; font-weight: bold; color: var(--unpaid-text); }
.grid > * { min-width: 0; }
.wide, .address { grid-column: 1 / -1; }
.address { display: grid; grid-template-columns: repeat(2, 1fr); gap: 10px 14px; padding: 12px 14px 14px; border: 1px solid var(--button-line); border-radius: 14px; background: var(--soft); }
.address .caption { grid-column: 1 / -1; font-weight: bold; }
@media (max-width: 700px) { .grid, .address { grid-template-columns: 1fr; } }
</style>
