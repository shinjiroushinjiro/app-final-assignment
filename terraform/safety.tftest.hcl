# 作る前の試験: 入口と料金に関わる設定を、設計図で確かめる。
# にせ物の AWS（mock）を使うので、AWS には何も作らず、料金もかからない。実行: terraform test

mock_provider "aws" {
  override_data {
    target = data.aws_availability_zones.available
    values = {
      names = ["ap-southeast-2a", "ap-southeast-2b"]
    }
  }
}

variables {
  my_ip          = "203.0.113.10" # 説明用のダミー
  ssh_public_key = "ssh-ed25519 AAAAdummy"
}

run "entrances_and_size" {
  # にせ物の上の apply。ID どうしのつながりを比べるために使う
  command = apply

  variables {
    create_db = true
  }

  assert {
    condition = (
      aws_vpc_security_group_ingress_rule.ssh.cidr_ipv4 == "203.0.113.10/32" &&
      aws_vpc_security_group_ingress_rule.ssh.from_port == 22 &&
      aws_vpc_security_group_ingress_rule.ssh.to_port == 22
    )
    error_message = "サーバーの入口は、自分の IP からの 22 番だけにします。"
  }

  assert {
    condition     = aws_db_instance.main[0].publicly_accessible == false
    error_message = "DB が外から見える設定になっています。"
  }

  assert {
    condition = (
      aws_vpc_security_group_ingress_rule.db_from_web[0].referenced_security_group_id == aws_security_group.web.id &&
      aws_vpc_security_group_ingress_rule.db_from_web[0].cidr_ipv4 == null &&
      aws_vpc_security_group_ingress_rule.db_from_web[0].from_port == 3306 &&
      aws_vpc_security_group_ingress_rule.db_from_web[0].to_port == 3306
    )
    error_message = "DB の入口は、サーバーからの 3306 番だけにします。"
  }

  assert {
    condition = (
      aws_instance.web.instance_type == "t3.micro" &&
      aws_db_instance.main[0].instance_class == "db.t4g.micro" &&
      aws_db_instance.main[0].multi_az == false
    )
    error_message = "大きさと台数は、無料プランの対象の 1 台ずつにします。"
  }

  assert {
    condition = (
      aws_instance.web.metadata_options[0].http_tokens == "required" &&
      aws_instance.web.root_block_device[0].encrypted &&
      aws_db_instance.main[0].storage_encrypted
    )
    error_message = "IMDSv2 と暗号化が外れています。"
  }

  assert {
    condition = (
      aws_db_instance.main[0].manage_master_user_password &&
      aws_db_instance.main[0].password == null
    )
    error_message = "DB のパスワードは、設計図に書かず、AWS に任せます。"
  }
}

# 第 1 段階（何も指定しない時）は、データベースの物を 1 つも作らない
run "server_only_by_default" {
  command = plan

  assert {
    condition = (
      length(aws_db_instance.main) == 0 &&
      length(aws_db_subnet_group.main) == 0 &&
      length(aws_security_group.db) == 0 &&
      length(aws_vpc_security_group_ingress_rule.db_from_web) == 0 &&
      length(aws_subnet.db) == 0
    )
    error_message = "第 1 段階では、データベースの物を作りません。"
  }
}

run "reject_open_to_everyone" {
  command = plan

  variables {
    my_ip = "0.0.0.0"
  }

  expect_failures = [var.my_ip]
}
