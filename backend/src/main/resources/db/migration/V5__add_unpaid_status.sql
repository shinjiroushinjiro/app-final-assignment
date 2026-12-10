-- 段階 3: 状態に「未払い」（渡したのに払っていない）を足す。
ALTER TABLE inquiries DROP CHECK chk_inquiries_status;
ALTER TABLE inquiries
    ADD CONSTRAINT chk_inquiries_status CHECK (status IN ('ON_HOLD', 'CONSULTING', 'ACCEPTED', 'UNPAID', 'DONE'));
