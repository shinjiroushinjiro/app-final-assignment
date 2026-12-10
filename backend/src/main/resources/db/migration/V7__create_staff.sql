-- 使う人の名前（機能 F-1）。名前はどれも架空。
-- 席（slot）は 1〜5 の 5 つだけ（5 人まで）。1 番の席が店長で、消せない。
-- 名前の比べ方は utf8mb4_0900_bin（初期の比べ方は「は」と「ば」を同じとみなすため）。
CREATE TABLE staff (
    id   BIGINT      NOT NULL AUTO_INCREMENT,
    slot TINYINT     NOT NULL,
    name VARCHAR(40) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uq_staff_slot UNIQUE (slot),
    CONSTRAINT uq_staff_name UNIQUE (name),
    CONSTRAINT chk_staff_slot CHECK (slot BETWEEN 1 AND 5),
    CONSTRAINT chk_staff_name CHECK (CHAR_LENGTH(name) > 0)
) ENGINE = InnoDB;

INSERT INTO staff (slot, name) VALUES (1, '花村'), (2, '森');

-- 受けた人は、受けた時の名前の文字を残す（後で改名・削除しても、前の記録は変わらない）。前の記録は空。
ALTER TABLE inquiries ADD COLUMN received_by VARCHAR(40) NULL;
