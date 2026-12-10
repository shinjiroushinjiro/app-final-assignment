#!/bin/bash
# サーバー（Amazon Linux 2023）の上で動かす設定。何度実行してもよい。
# 使い方: sudo bash setup.sh <DB の接続先> [管理者の利用者名]
#   管理者のパスワードは、聞かれたら貼る（画面に出ない・どこにも保存しない）。
#   アプリ用のパスワードは、ここで自動で作り、root だけが読めるファイルに置く。
set -euo pipefail
umask 077

DB_HOST="${1:?使い方: sudo bash setup.sh <DB の接続先> [管理者の利用者名]}"
DB_ADMIN="${2:-appadmin}"
DB_NAME=inquiry
MIGRATOR=inquiry_migrator
APP_USER=inquiry_app
HERE="$(cd "$(dirname "$0")" && pwd)"
CA=/etc/inquiry/rds-ca.pem

[[ "$DB_HOST" =~ ^[A-Za-z0-9.-]+$ ]] || { echo "接続先の形が違います"; exit 1; }
[[ "$DB_ADMIN" =~ ^[A-Za-z0-9_]+$ ]] || { echo "利用者名の形が違います"; exit 1; }
for f in inquiry.jar dist nginx.conf inquiry.service; do
  [ -e "$HERE/$f" ] || { echo "$f がありません"; exit 1; }
done

echo "1/5 道具を入れます"
dnf install -y java-25-amazon-corretto-headless nginx mariadb105 openssl

echo "2/5 DB の証明書を置きます"
install -d -m 755 /etc/inquiry
if [ -n "${RDS_CA_FILE:-}" ]; then
  # 手元の予行演習だけで使う（AWS では指定しない）
  install -m 644 "$RDS_CA_FILE" "$CA"
else
  curl -fsS --proto '=https' -o "$CA" https://truststore.pki.rds.amazonaws.com/global/global-bundle.pem
  chmod 644 "$CA"
fi

echo "3/5 DB の利用者を作ります"
read -rsp "管理者（$DB_ADMIN）のパスワードを貼って Enter: " ADMIN_PW
echo
MIGRATOR_PW="$(openssl rand -hex 24)"
APP_PW="$(openssl rand -hex 24)"
# パスワードは命令の行に出さず、標準入力で渡す
{
  for db in "$DB_NAME" "${DB_NAME}_meta"; do
    printf 'CREATE DATABASE IF NOT EXISTS `%s` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;\n' "$db"
  done
  for user in "$MIGRATOR" "$APP_USER"; do
    printf "CREATE USER IF NOT EXISTS '%s'@'%%';\n" "$user"
  done
  printf "ALTER USER '%s'@'%%' IDENTIFIED BY '%s' REQUIRE SSL;\n" "$MIGRATOR" "$MIGRATOR_PW"
  printf "ALTER USER '%s'@'%%' IDENTIFIED BY '%s' REQUIRE SSL;\n" "$APP_USER" "$APP_PW"
  printf "GRANT SELECT, INSERT, UPDATE, DELETE ON \`%s\`.* TO '%s'@'%%';\n" "$DB_NAME" "$APP_USER"
  printf "GRANT ALL PRIVILEGES ON \`%s\`.* TO '%s'@'%%';\n" "$DB_NAME" "$MIGRATOR"
  printf "GRANT ALL PRIVILEGES ON \`%s\`.* TO '%s'@'%%';\n" "${DB_NAME}_meta" "$MIGRATOR"
} | MYSQL_PWD="$ADMIN_PW" mariadb -h "$DB_HOST" -u "$DB_ADMIN" --ssl-ca="$CA" --ssl-verify-server-cert
unset ADMIN_PW

echo "4/5 アプリを置きます"
id inquiry >/dev/null 2>&1 || useradd --system --no-create-home --shell /sbin/nologin inquiry
install -d -m 755 /opt/inquiry
install -m 644 "$HERE/inquiry.jar" /opt/inquiry/inquiry.jar
rm -rf /opt/inquiry/dist
cp -r "$HERE/dist" /opt/inquiry/dist
chmod -R u=rwX,go=rX /opt/inquiry/dist
URL="jdbc:mariadb://$DB_HOST:3306/$DB_NAME?sslMode=verify-full&serverSslCert=$CA"
# 前のファイルがあっても、root だけが読める状態で作り直す
install -m 600 /dev/null /etc/inquiry/inquiry.env
printf '%s\n' \
  "MYSQL_DATABASE=$DB_NAME" \
  "MYSQL_USER=$MIGRATOR" \
  "MYSQL_PASSWORD=$MIGRATOR_PW" \
  "MYSQL_APP_USER=$APP_USER" \
  "MYSQL_APP_PASSWORD=$APP_PW" \
  "SPRING_DATASOURCE_URL=$URL" \
  "SPRING_FLYWAY_URL=$URL" \
  > /etc/inquiry/inquiry.env

echo "5/5 起動します"
install -m 644 "$HERE/nginx.conf" /etc/nginx/nginx.conf
install -m 644 "$HERE/inquiry.service" /etc/systemd/system/inquiry.service
systemctl daemon-reload
systemctl enable nginx inquiry
systemctl restart nginx inquiry

for _ in $(seq 1 60); do
  if curl -fsS -o /dev/null -H 'Host: 127.0.0.1' http://127.0.0.1:8080/api/session 2>/dev/null; then
    echo "成功: アプリが起動して、データベースにつながりました。"
    exit 0
  fi
  sleep 2
done
echo "アプリが答えません。sudo journalctl -u inquiry -n 50 を見てください。"
exit 1
