-- 何回目の内容か。書き足すたびに 1 増やし、古い画面からの保存を断るために使う（要件定義書 8 章）。
-- 前からある記録は 1 になる。
ALTER TABLE inquiries
    ADD COLUMN version INT NOT NULL DEFAULT 1;
