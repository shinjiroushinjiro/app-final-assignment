-- 段階 3: 受け取り方・届け先・支払い・カードの欄。どれも空でもよい。
-- カード番号と口座番号の欄は作らない（要件定義書 9 章）。
ALTER TABLE inquiries
    ADD COLUMN receive_way    VARCHAR(10)  NULL,
    ADD COLUMN postal_code    VARCHAR(8)   NULL,
    ADD COLUMN prefecture     VARCHAR(10)  NULL,
    ADD COLUMN city           VARCHAR(100) NULL,
    ADD COLUMN building       VARCHAR(100) NULL,
    ADD COLUMN payment_method VARCHAR(10)  NULL,
    ADD COLUMN paid           BOOLEAN      NOT NULL DEFAULT FALSE,
    ADD COLUMN card_message   VARCHAR(100) NULL,
    ADD COLUMN no_card        BOOLEAN      NOT NULL DEFAULT FALSE,
    ADD CONSTRAINT chk_inquiries_receive_way CHECK (receive_way IN ('VISIT', 'DELIVERY')),
    ADD CONSTRAINT chk_inquiries_payment_method CHECK (payment_method IN ('CASH', 'QR', 'TRANSFER'));

-- 受付中の条件が増えたので、前から受付中の記録は保留に戻す。
-- 版の番号も増やし、前に開いた画面からの保存は断る。
UPDATE inquiries SET status = 'ON_HOLD', version = version + 1 WHERE status = 'ACCEPTED';
