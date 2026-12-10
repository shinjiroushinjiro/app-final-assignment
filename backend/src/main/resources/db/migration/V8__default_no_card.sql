-- メッセージカードは、最初から「カードなし」にする（受付中の条件から外れる）。
-- カードの欄だけが空で保留だった記録は、受付中にする。版の番号を増やし、前に開いた画面からの保存は断る。
UPDATE inquiries SET status = 'ACCEPTED', version = version + 1
WHERE status = 'ON_HOLD' AND card_message IS NULL AND no_card = FALSE
  AND customer_name IS NOT NULL AND request_detail IS NOT NULL AND budget IS NOT NULL
  AND pickup_date IS NOT NULL AND pickup_time IS NOT NULL
  AND receive_way IS NOT NULL AND payment_method IS NOT NULL
  AND (receive_way <> 'DELIVERY' OR (prefecture IS NOT NULL AND city IS NOT NULL));

UPDATE inquiries SET no_card = TRUE WHERE card_message IS NULL;

ALTER TABLE inquiries ALTER COLUMN no_card SET DEFAULT TRUE;
