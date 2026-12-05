# 보안 그룹 설명(description)은 AWS가 영문·일부 기호만 받는다.

# API 서버: 80·443·22만 연다. 8080(앱)·8081(헬스)은 열지 않는다 — 앱은 nginx 뒤에 있다.
# 22는 배포(GitHub Actions)와 관리 접속용이다. Actions 접속 IP가 계속 바뀌어 범위를 좁히지 않고,
# 비밀번호 로그인은 막혀 있어 키로만 들어온다.
resource "aws_security_group" "api" {
  name        = "tripagora-api"
  description = "Trip Agora API server - HTTP, HTTPS and key-only SSH"
  vpc_id      = aws_vpc.main.id

  tags = {
    Name = "tripagora-api"
  }
}

resource "aws_vpc_security_group_ingress_rule" "api_http" {
  security_group_id = aws_security_group.api.id
  description       = "HTTP for certbot challenge and HTTPS redirect"
  cidr_ipv4         = "0.0.0.0/0"
  ip_protocol       = "tcp"
  from_port         = 80
  to_port           = 80
}

resource "aws_vpc_security_group_ingress_rule" "api_https" {
  security_group_id = aws_security_group.api.id
  description       = "HTTPS"
  cidr_ipv4         = "0.0.0.0/0"
  ip_protocol       = "tcp"
  from_port         = 443
  to_port           = 443
}

resource "aws_vpc_security_group_ingress_rule" "api_ssh" {
  for_each = toset(var.ssh_allowed_cidrs)

  security_group_id = aws_security_group.api.id
  description       = "SSH with key only - deploy and admin"
  cidr_ipv4         = each.value
  ip_protocol       = "tcp"
  from_port         = 22
  to_port           = 22
}

# 나가는 쪽은 열어 둔다: 카카오·FCM·S3·ECR 등 외부 API와 RDS.
resource "aws_vpc_security_group_egress_rule" "api_all" {
  security_group_id = aws_security_group.api.id
  description       = "Outbound to external APIs and RDS"
  cidr_ipv4         = "0.0.0.0/0"
  ip_protocol       = "-1"
}

# DB: API 서버 보안 그룹에서 오는 3306만 받는다. 나가는 규칙은 두지 않는다
# (Terraform은 새 보안 그룹의 기본 나가는 규칙을 지운다).
resource "aws_security_group" "db" {
  name        = "tripagora-db"
  description = "Trip Agora RDS MySQL - only from the API server security group"
  vpc_id      = aws_vpc.main.id

  tags = {
    Name = "tripagora-db"
  }
}

resource "aws_vpc_security_group_ingress_rule" "db_mysql_from_api" {
  security_group_id            = aws_security_group.db.id
  description                  = "MySQL from the API server"
  referenced_security_group_id = aws_security_group.api.id
  ip_protocol                  = "tcp"
  from_port                    = 3306
  to_port                      = 3306
}
