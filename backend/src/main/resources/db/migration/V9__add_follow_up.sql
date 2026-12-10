-- 段階 5-1: 相談中と、こちらから電話する。
-- 電話のメモは、「電話しない」に戻しても残す。
ALTER TABLE inquiries
    ADD COLUMN consulting     BOOLEAN      NOT NULL DEFAULT FALSE,
    ADD COLUMN call_requested BOOLEAN      NOT NULL DEFAULT FALSE,
    ADD COLUMN call_memo      VARCHAR(500) NULL;
