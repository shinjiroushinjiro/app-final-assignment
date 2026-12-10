-- 後から書き足す欄（機能 F-3）。段階 2 の「受付中」の条件になる 4 つ。
-- すべて空でもよい（急いでいる電話では書けないため。前からある記録にも値が無い）。
-- 予算と時刻は、仕事で言う粗さ（「3000円くらい」「午前中」）で残せるよう、文字にする。
ALTER TABLE inquiries
    ADD COLUMN request_detail VARCHAR(100) NULL,
    ADD COLUMN budget         VARCHAR(20)  NULL,
    ADD COLUMN pickup_date    DATE         NULL,
    ADD COLUMN pickup_time    VARCHAR(20)  NULL;
