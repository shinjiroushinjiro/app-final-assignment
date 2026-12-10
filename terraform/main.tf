# ネットワークとサーバー 1 台。設計は docs/aws-design.md。確かめたら terraform destroy で消す。

terraform {
  required_version = ">= 1.17.2"

  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "6.75.0"
    }
  }
}

provider "aws" {
  region = "ap-southeast-2" # シドニー

  default_tags {
    tags = {
      Project = "app-final-assignment"
    }
  }
}

# 下の 2 つは terraform.tfvars に書く（Git に入れない。見本は terraform.tfvars.example）
variable "my_ip" {
  description = "自分の PC のインターネット上の IP アドレス"
  type        = string

  validation {
    condition     = can(cidrnetmask("${var.my_ip}/32")) && var.my_ip != "0.0.0.0"
    error_message = "my_ip は IPv4 アドレスだけを書きます（/32 は付けない）。"
  }
}

# 公開鍵（.pub）を terraform/ に ssh.pub という名前で写しておく（Git に入れない）。秘密鍵は写さない
variable "public_key_path" {
  description = "SSH の公開鍵のファイル（.pub）の場所"
  type        = string
  default     = "ssh.pub"

  validation {
    condition     = endswith(var.public_key_path, ".pub")
    error_message = "公開鍵（.pub）を指定します。秘密鍵は指定しません。"
  }
}

# Amazon Linux 2023 の最新の OS イメージ
data "aws_ssm_parameter" "al2023" {
  name = "/aws/service/ami-amazon-linux-latest/al2023-ami-kernel-default-x86_64"
}

data "aws_availability_zones" "available" {
  state = "available"
}

# --- ネットワーク ---
resource "aws_vpc" "main" {
  cidr_block           = "10.0.0.0/16"
  enable_dns_support   = true
  enable_dns_hostnames = true
}

resource "aws_subnet" "public" {
  vpc_id                  = aws_vpc.main.id
  cidr_block              = "10.0.1.0/24"
  availability_zone       = data.aws_availability_zones.available.names[0]
  map_public_ip_on_launch = true
}

resource "aws_internet_gateway" "main" {
  vpc_id = aws_vpc.main.id
}

resource "aws_route_table" "public" {
  vpc_id = aws_vpc.main.id

  route {
    cidr_block = "0.0.0.0/0"
    gateway_id = aws_internet_gateway.main.id
  }
}

resource "aws_route_table_association" "public" {
  subnet_id      = aws_subnet.public.id
  route_table_id = aws_route_table.public.id
}

# --- 門番: 入口は、自分の IP からの SSH だけ（画面は SSH の通り道で開く） ---
resource "aws_security_group" "web" {
  name        = "inquiry-web"
  description = "SSH from my IP only"
  vpc_id      = aws_vpc.main.id
}

resource "aws_vpc_security_group_ingress_rule" "ssh" {
  security_group_id = aws_security_group.web.id
  cidr_ipv4         = "${var.my_ip}/32"
  from_port         = 22
  to_port           = 22
  ip_protocol       = "tcp"
}

# 外向き（ソフトの配布元と DB へ）
resource "aws_vpc_security_group_egress_rule" "all" {
  security_group_id = aws_security_group.web.id
  cidr_ipv4         = "0.0.0.0/0"
  ip_protocol       = "-1"
}

# --- サーバー（画面と裏側を同じ 1 台に置く） ---
resource "aws_key_pair" "main" {
  key_name   = "inquiry"
  public_key = trimspace(file(var.public_key_path))

  lifecycle {
    precondition {
      condition     = startswith(file(var.public_key_path), "ssh-ed25519 ")
      error_message = "ssh-ed25519 の公開鍵のファイルを指定します。"
    }
  }
}

resource "aws_instance" "web" {
  ami                    = data.aws_ssm_parameter.al2023.value
  instance_type          = "t3.micro"
  subnet_id              = aws_subnet.public.id
  vpc_security_group_ids = [aws_security_group.web.id]
  key_name               = aws_key_pair.main.key_name

  # 忙しい時の追加料金が出ない設定にする
  credit_specification {
    cpu_credits = "standard"
  }

  # サーバーの情報を取る窓口は、安全な方式（IMDSv2）だけ
  metadata_options {
    http_tokens = "required"
  }

  root_block_device {
    volume_size           = 8
    volume_type           = "gp3"
    encrypted             = true
    delete_on_termination = true
  }

  # OS イメージの新版が出ても、勝手に作り直さない
  lifecycle {
    ignore_changes = [ami]
  }

  depends_on = [aws_route_table_association.public]
}

output "server_ip" {
  value = aws_instance.web.public_ip
}
