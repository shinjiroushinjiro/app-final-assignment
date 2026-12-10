-- 店長のログインのパスワード（機能 F-1）。1 件だけ。
-- パスワードそのものは置かない。元に戻せない形にした値（BCrypt）だけを置く。
-- 忘れた時は、この表の行を消すと、最初の設定からやり直せる。
CREATE TABLE login_password (
    id            TINYINT      NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT chk_login_password_single CHECK (id = 1)
) ENGINE = InnoDB;
