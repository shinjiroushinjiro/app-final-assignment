# データベース（RDS for MySQL）。サーバーからだけ接続できる。
# 段階を分けて作る: 最初は create_db = false（サーバーだけ）。確かめてから true にする。
# 作った後に false へ戻すと、データベースは中身ごと消える。
variable "create_db" {
  description = "データベースも作るか"
  type        = bool
  default     = false
}

# DB 用の区画（インターネットへの道が無い）。RDS は 1 台でも、場所（AZ）の違う区画が 2 つ要る
resource "aws_subnet" "db" {
  for_each = { for k, v in {
    a = { cidr = "10.0.11.0/24", az_index = 0 }
    b = { cidr = "10.0.12.0/24", az_index = 1 }
  } : k => v if var.create_db }

  vpc_id            = aws_vpc.main.id
  cidr_block        = each.value.cidr
  availability_zone = data.aws_availability_zones.available.names[each.value.az_index]
}

resource "aws_db_subnet_group" "main" {
  count = var.create_db ? 1 : 0

  name       = "inquiry-db"
  subnet_ids = [for s in aws_subnet.db : s.id]
}

# 門番: サーバーの門番が付いた物からだけ、3306 番を通す
resource "aws_security_group" "db" {
  count = var.create_db ? 1 : 0

  name        = "inquiry-db"
  description = "MySQL from web server only"
  vpc_id      = aws_vpc.main.id
}

resource "aws_vpc_security_group_ingress_rule" "db_from_web" {
  count = var.create_db ? 1 : 0

  security_group_id            = aws_security_group.db[0].id
  referenced_security_group_id = aws_security_group.web.id
  from_port                    = 3306
  to_port                      = 3306
  ip_protocol                  = "tcp"
}

resource "aws_db_instance" "main" {
  count = var.create_db ? 1 : 0

  identifier     = "inquiry-db"
  engine         = "mysql"
  engine_version = "9.7"
  instance_class = "db.t4g.micro"

  allocated_storage = 20
  storage_type      = "gp3"
  storage_encrypted = true

  username = "appadmin"
  # パスワードは AWS が作って Secrets Manager にしまう。ファイルにも state にも書かない
  manage_master_user_password = true

  db_subnet_group_name   = aws_db_subnet_group.main[0].name
  vpc_security_group_ids = [aws_security_group.db[0].id]
  publicly_accessible    = false
  multi_az               = false

  # 学習用: その日に消すので、控え（バックアップ）を残さない。本番ではしない設定
  backup_retention_period  = 0
  delete_automated_backups = true
  skip_final_snapshot      = true
  deletion_protection      = false
}

output "db_address" {
  value = one(aws_db_instance.main[*].address)
}
