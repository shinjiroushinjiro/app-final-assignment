-- 問い合わせの表（機能 F-2「素早い登録」の分）。
-- 必ず要るのは電話番号だけ。名前は空でもよい（空なら保留）。
-- 文字数の上限は、要件定義書のとおり（名前 40、電話番号 20）。
-- 受けた日時は、日本時間の値を入れる（アプリが日本時間にそろえる）。
CREATE TABLE inquiries (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    customer_name VARCHAR(40)  NULL,
    phone         VARCHAR(20)  NOT NULL,
    status        VARCHAR(20)  NOT NULL DEFAULT 'ON_HOLD',
    received_at   DATETIME     NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT chk_inquiries_phone  CHECK (CHAR_LENGTH(phone) > 0),
    CONSTRAINT chk_inquiries_status CHECK (status IN ('ON_HOLD', 'CONSULTING', 'ACCEPTED', 'DONE'))
) ENGINE = InnoDB;
