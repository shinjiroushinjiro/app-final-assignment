#!/bin/sh
# データベースの利用者と、権限を作る。
#   アプリが使う人: データの出し入れ（読む・足す・直す・消す）だけ。表を作る・消す・変える権限は渡さない。
#   表を作る人（Flyway）: そのデータベースの全権限。
# データベースは 2 組作る:
#   本物 …… ${MYSQL_DATABASE}（手元のデータ）
#   試験用 … ${MYSQL_DATABASE}_test（DB を使う試験が、作り直したり消したりする。手元のデータとは別）
# それぞれに、Flyway の履歴の表だけを置く別のデータベース（<名前>_meta）を作る。
# 履歴の方は、「表を作る人」だけが使える。アプリ用ユーザーには、何も渡さない（履歴を読む・消すことができない）。
# 最初の起動の時だけ、MySQL の入れ物の中で、管理者の権限で動く。
# パスワードは、入れ物の環境変数（.env 由来）から読む。このファイルには書かない（SQL は標準入力で渡す）。
(
  : "${MYSQL_APP_USER:?MYSQL_APP_USER がありません}"
  : "${MYSQL_APP_PASSWORD:?MYSQL_APP_PASSWORD がありません}"
  : "${MYSQL_DATABASE:?MYSQL_DATABASE がありません}"
  : "${MYSQL_USER:?MYSQL_USER がありません}"
  {
    printf '%s\n' "CREATE USER IF NOT EXISTS '${MYSQL_APP_USER}'@'%' IDENTIFIED BY '${MYSQL_APP_PASSWORD}';"
    printf '%s\n' "ALTER USER '${MYSQL_APP_USER}'@'%' IDENTIFIED BY '${MYSQL_APP_PASSWORD}';"
    for db in "${MYSQL_DATABASE}" "${MYSQL_DATABASE}_test"; do
      printf '%s\n' "CREATE DATABASE IF NOT EXISTS \`${db}\` CHARACTER SET utf8mb4;"
      printf '%s\n' "CREATE DATABASE IF NOT EXISTS \`${db}_meta\` CHARACTER SET utf8mb4;"
      printf '%s\n' "GRANT SELECT, INSERT, UPDATE, DELETE ON \`${db}\`.* TO '${MYSQL_APP_USER}'@'%';"
      printf '%s\n' "GRANT ALL PRIVILEGES ON \`${db}\`.* TO '${MYSQL_USER}'@'%';"
      printf '%s\n' "GRANT ALL PRIVILEGES ON \`${db}_meta\`.* TO '${MYSQL_USER}'@'%';"
    done
  } | MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot
)
