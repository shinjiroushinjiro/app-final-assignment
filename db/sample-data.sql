-- 画面を試す・写真を撮るための見本（全部架空）。今の決まりに合う内容だけを入れる。
-- 注意: 問い合わせを【全部消して】入れ直す。残したい記録がある時は、先に写しを作る。
-- 使い方（DB を起動してから、このリポジトリの一番上で）:
--   docker exec -i inquiry-db sh -c 'MYSQL_PWD="$MYSQL_PASSWORD" mysql --default-character-set=utf8mb4 -u"$MYSQL_USER" "$MYSQL_DATABASE"' < db/sample-data.sql

-- 日本時間の今。受取日は今日から数えるので、いつ入れても「今日」「期限切れ」が出る
SET @now = CONVERT_TZ(UTC_TIMESTAMP(), '+00:00', '+09:00');
SET @today = DATE(@now);

START TRANSACTION;
DELETE FROM inquiries;

INSERT INTO inquiries
    (customer_name, phone, status, received_at, request_detail, budget, pickup_date, pickup_time,
     receive_way, postal_code, prefecture, city, building, payment_method, paid, card_message, no_card,
     received_by, consulting, call_requested, call_memo, memo, cancelled)
VALUES
-- 受付中: 全部の欄がそろっている
('見本 さくら', '000-0000-0001', 'ACCEPTED', @now - INTERVAL 3 DAY, '花束（誕生日）', '5000円', @today, '午前中',
 'VISIT', NULL, NULL, NULL, NULL, 'CASH', 0, 'お誕生日おめでとう', 0, '花村', 0, 0, NULL, 'ピンク系でまとめる', 0),
('見本 はると', '000-0000-0002', 'ACCEPTED', @now - INTERVAL 5 DAY, 'アレンジ（開店祝い）', '15000円', @today + INTERVAL 1 DAY, '13〜14時',
 'DELIVERY', '000-0000', '架空県', '架空市みどり町1-2', '見本ビル 1階', 'TRANSFER', 1, '祝 開店', 0, '森', 0, 0, NULL, '立て札は赤字。配達の前に在庫を確認', 0),
('見本 ゆい', '000-0000-0003', 'ACCEPTED', @now - INTERVAL 1 DAY, '花束（送別）', '3000円', @today + INTERVAL 3 DAY, '17:30',
 'VISIT', NULL, NULL, NULL, NULL, 'QR', 1, NULL, 1, '花村', 0, 0, NULL, NULL, 0),
('架空商店 見本', '000-0000-0004', 'ACCEPTED', @now - INTERVAL 2 DAY, 'スタンド花', '20000円', @today + INTERVAL 7 DAY, '9〜10時',
 'DELIVERY', '000-0000', '架空県', '架空市あおば通3-4', NULL, 'TRANSFER', 0, '祝 十周年', 0, '花村', 0, 0, NULL, '回収は翌日の夕方', 0),
-- 保留: 抜けがある・こちらから電話する
(NULL, '000-0000-0005', 'ON_HOLD', @now - INTERVAL 2 HOUR, NULL, NULL, NULL, NULL,
 NULL, NULL, NULL, NULL, NULL, NULL, 0, NULL, 1, '森', 0, 1, '着信あり。掛け直す', NULL, 0),
('見本 あおい', '000-0000-0006', 'ON_HOLD', @now - INTERVAL 1 DAY, '花束', '4000円', NULL, NULL,
 'VISIT', NULL, NULL, NULL, NULL, NULL, 0, NULL, 1, '花村', 0, 0, NULL, '受取日は家族と相談して連絡くれる', 0),
('見本 りく', '000-0000-0007', 'ON_HOLD', @now - INTERVAL 4 DAY, '鉢植え（胡蝶蘭）', '12000円', @today - INTERVAL 1 DAY, '午後中',
 'VISIT', NULL, NULL, NULL, NULL, 'CASH', 0, NULL, 1, '森', 0, 1, '色の在庫を確かめて電話する', NULL, 0),
('見本 ひな', '000-0000-0008', 'ON_HOLD', @now - INTERVAL 5 HOUR, '仏花', NULL, @today + INTERVAL 2 DAY, NULL,
 NULL, NULL, NULL, NULL, NULL, NULL, 0, NULL, 1, '森', 0, 0, NULL, '予算は来店の時に聞く', 0),
('見本 そうた', '000-0000-0009', 'ON_HOLD', @now - INTERVAL 6 HOUR, NULL, NULL, @today + INTERVAL 10 DAY, NULL,
 NULL, NULL, NULL, NULL, NULL, NULL, 0, NULL, 1, '花村', 0, 0, NULL, NULL, 0),
-- 相談中: まだ頼むか決まっていない
('見本 めい', '000-0000-0010', 'CONSULTING', @now - INTERVAL 1 DAY, '結婚式のブーケ', NULL, NULL, NULL,
 NULL, NULL, NULL, NULL, NULL, NULL, 0, NULL, 1, '花村', 1, 1, '金曜ごろ電話する', '白と緑が希望。写真を送ってもらう', 0),
('見本 いつき', '000-0000-0011', 'CONSULTING', @now - INTERVAL 3 DAY, '定期のお花', '月3000円', NULL, NULL,
 NULL, NULL, NULL, NULL, NULL, NULL, 0, NULL, 1, '森', 1, 0, NULL, '曜日は考え中', 0),
-- 未払い: 渡したが、支払いがまだ
('見本 かえで', '000-0000-0012', 'UNPAID', @now - INTERVAL 8 DAY, '花束（記念日）', '6000円', @today - INTERVAL 2 DAY, '18時以降',
 'VISIT', NULL, NULL, NULL, NULL, 'CASH', 0, 'いつもありがとう', 0, '花村', 0, 0, NULL, '次の来店で支払い', 0),
-- 完了と、取りやめ
('見本 なぎ', '000-0000-0013', 'DONE', @now - INTERVAL 12 DAY, 'アレンジ（お見舞い）', '4000円', @today - INTERVAL 6 DAY, '10〜11時',
 'VISIT', NULL, NULL, NULL, NULL, 'QR', 1, NULL, 1, '森', 0, 0, NULL, '香りの強い花は避けた', 0),
('見本 こはる', '000-0000-0014', 'DONE', @now - INTERVAL 9 DAY, '花束', '3000円', @today - INTERVAL 3 DAY, '午前中',
 'VISIT', NULL, NULL, NULL, NULL, 'CASH', 0, NULL, 1, '花村', 0, 0, NULL, '都合が悪くなり取りやめ', 1);

COMMIT;
