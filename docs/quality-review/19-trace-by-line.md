# 第 19 回: 要件定義書を 1 行ずつ照らす（2026-12-10。段階 8-1）

行番号は、この日の `docs/requirements.md` のもの。印: ✔ あり／△ 違いがある／✕ まだ（段階）／― 対象外（見出し・空行・背景・理由・運用）。
根拠は主なファイル。画面を今回あらためて見ていない行も、コードと試験を根拠にしている。

## 技術（1〜25 行）
- ― 1〜10、22 は段階 9、23 は使わない
- ✔ 11 Java 25／12 Kotlin／13・14 Spring（`build.gradle.kts`）／15 Gradle Wrapper／16 `db/migration`／17 MariaDB ドライバー／19・20 `package.json`／21 `docker-compose.yml`／24 `package.json`・CI／25 `allWarningsAsErrors`
- △ 18 Node.js 26.14.0。2026-12-09 に修正版 26.15.0 が出た（更新は承認待ち）

## 1〜3 章（26〜87 行）
- ― 26〜27、29〜30、32〜35、38、40、47、49〜50、53〜55、57、59〜60、63〜64、66〜84、87
- ✕ 28・31（1 章の空欄。ユーザーが書く）／56・61（段階 9）／65（段階 8-4・9）
- ✔ 36・37・39 `InquiryForm.vue`／41・42・48 状態の表示／43 `need-row`・開いた時のカーソル／44・45 状態の印／46 支払いの列と「完了（未支払い）」／51・52 受けた日時と人／58 `style.css`／62 構成／85・86 `style.css`・`App.vue`

## 4〜5 章（88〜119 行）
- ― 88〜90、106〜112
- ✔ 91 F-1 `AuthGate.vue`・`StaffPicker.vue`／92 F-2／93 F-3 `InquiryEditForm.vue`／94 F-4 `Inquiry.kt`／95・96 F-5 `InquiryList.vue`／97 F-6／98 F-7 `InquiryService.cancel`／99 F-8 `delete`／100 F-9 `style.css`／101 F-10 `CardField.vue`／102 F-11 `MemoField.vue`／103 F-12 `suggest.ts`／104 F-14
- ✕ 105 F-15（段階 7-2。後回し）／119（README の今後の課題。段階 8-3）
- ✔（作っていないことを確かめた） 113〜118

## 6 章（120〜165 行）
- ― 120〜121、123〜125、132、146〜149、164
- ✔ 122 `mock/`／126 `LoginPanel.vue`／127 `StaffPicker.vue`・`AuthGate.vue`／128・129 `InquiryList.vue`／130 登録と編集の欄／131 `style.css`／133 `order.ts` の `TABS`／134 `sortForList`／135 `dueLabel`／136 `tellWhere`／137 完了のボタン／138 `onEnter`・`toHalfWidth`／139 `TimePicker.vue`／140・142 `InquiryEditForm.vue`／143・144 `InquiryList.vue`・`style.css`／145 色
- △ 141「メモは最後に置く」: 編集の欄では、メモの後に「受けた日時」がある（小さい）
- 状態の図: ✔ 152〜161、163、165
- △ 150・151: 登録の欄の項目だけでは「受付中」にならない（書き足しで受付中になる）。図の簡略化
- △ 162「相談中 → 完了」: 今は「注文の取りやめ」でだけ完了にでき、「取りやめ」の印が付く（判断待ち）

## 7〜9 章（166〜222 行）
- ― 166〜169、173、175〜177、191、194〜195、201、208〜211、222
- ✔ 170 `db/migration`／171 `StaffStore.kt`・`V7`／172 `AuthController.kt`／174 `Inquiry.kt`
- ✔ 178 `InquiryList.vue`／179・180 `App.vue`／181・183 `InquiryService`／182 `InquiryEditForm.vue`／184〜186 `App.vue`／188・189 `AuthGate.vue`／190 `SecurityConfig.kt`／192 `LoginPanel.vue`／193 手順
- △ 187: 取りやめと削除は押せなくなるが、「保存中…」の文字は出ない（小さい）
- ✔ 196 `LocalOnlyGuardFilter.kt`・ログイン／198 架空のデータ／200 約 1 秒／202 日本時間（年を付ける判断が PC の時計だったので、今回直した）／203 `SecurityConfig.kt`／204 `InquiryValidation.kt`／205・206 同左・`past`／207 `App.vue`
- ✕ 197・199（段階 9）
- ✔ 212〜217（217 の速さは第 17 回で測定）、220
- ✕ 218・221（段階 9）／219 最新の Chrome（段階 8-2）

## 10〜12 章（223〜318 行）
- ― 223〜226、253、255、284〜286、314、318
- ✔ 227〜248 ディレクトリ（`SECURITY.md` は今回作った）、254 ポート
- ✕ 249〜252 の `deploy/`・`terraform/`、256〜283 インフラ（段階 9）
- ✔ 287〜313、315
- ✕ 316 受けた人の修正と報告の欄（段階 7-3。後回し）／317「素早く」の確認（段階 8-2）
