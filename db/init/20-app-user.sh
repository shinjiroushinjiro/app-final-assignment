#!/bin/sh
# アプリが使う DB ユーザーを作る。データの出し入れ（読む・足す・直す・消す）だけを許す。
# 表を作る・消す・変える権限は渡さない（それは「表を作る人」= Flyway のユーザーの役目）。
# 最初の起動の時だけ、MySQL の入れ物の中で、管理者の権限で動く。
# パスワードは、入れ物の環境変数（.env 由来）から読む。このファイルには書かない。
(
  : "${MYSQL_APP_USER:?MYSQL_APP_USER がありません}"
  : "${MYSQL_APP_PASSWORD:?MYSQL_APP_PASSWORD がありません}"
  : "${MYSQL_DATABASE:?MYSQL_DATABASE がありません}"
  MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot <<SQL
CREATE USER IF NOT EXISTS '${MYSQL_APP_USER}'@'%' IDENTIFIED BY '${MYSQL_APP_PASSWORD}';
ALTER USER '${MYSQL_APP_USER}'@'%' IDENTIFIED BY '${MYSQL_APP_PASSWORD}';
GRANT SELECT, INSERT, UPDATE, DELETE ON \`${MYSQL_DATABASE}\`.* TO '${MYSQL_APP_USER}'@'%';

-- Flyway の履歴の表だけを置く、別のデータベース。「表を作る人」だけが使える。
-- アプリ用ユーザーには、何も渡さない（履歴を読む・消すことができない）。
CREATE DATABASE IF NOT EXISTS \`${MYSQL_DATABASE}_meta\` CHARACTER SET utf8mb4;
GRANT ALL PRIVILEGES ON \`${MYSQL_DATABASE}_meta\`.* TO '${MYSQL_USER}'@'%';
SQL
)
