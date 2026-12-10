-- 段階 5-4: 注文の取りやめ。状態は「完了」にして、取りやめの印を付ける。
ALTER TABLE inquiries ADD COLUMN cancelled BOOLEAN NOT NULL DEFAULT FALSE;
