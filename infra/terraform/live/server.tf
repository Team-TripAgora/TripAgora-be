# API 서버 1대. 스케줄러·STOMP(메모리 브로커)가 서버 한 대를 전제로 한다.
# 접속과 배포 명령은 SSH(키 로그인)로 한다.

# Amazon Linux 2023 arm64의 최신 이미지(AWS 공개 SSM 파라미터).
# 서버를 만든 뒤에는 ami 변경을 무시하므로, 새 이미지가 나와도 서버가 몰래 바뀌지 않는다.
data "aws_ssm_parameter" "al2023_arm64" {
  name = "/aws/service/ami-amazon-linux-latest/al2023-ami-kernel-default-arm64"
}

# 서버에 넣는 SSH 공개 키. 비공개 키는 운영자 PC와 GitHub Secret(EC2_PRIVATE_KEY)에만 있다.
resource "aws_key_pair" "api" {
  key_name   = "tripagora-api"
  public_key = var.ssh_public_key
}

resource "aws_instance" "api" {
  ami                    = data.aws_ssm_parameter.al2023_arm64.insecure_value
  instance_type          = "t4g.small"
  subnet_id              = aws_subnet.public["a"].id
  vpc_security_group_ids = [aws_security_group.api.id]
  iam_instance_profile   = aws_iam_instance_profile.api_server.name
  key_name               = aws_key_pair.api.key_name

  # 첫 부팅 때 한 번 도는 준비 스크립트. 비밀값은 넣지 않는다(콘솔·메타데이터에서 보인다).
  # Windows에서 체크아웃하면 줄바꿈이 CRLF가 될 수 있다. bash는 \r 때문에 깨지므로 모두 지운다.
  user_data = replace(templatefile("${path.module}/server_user_data.sh.tftpl", {
    domain        = local.api_domain
    eip           = aws_eip.api.public_ip
    certbot_email = local.certbot_email
    nginx_conf    = file("${path.module}/../../nginx/tripagora.conf")
  }), "\r", "")

  root_block_device {
    volume_type           = "gp3"
    volume_size           = 20
    encrypted             = true
    delete_on_termination = true
  }

  # IMDSv2만. 앱은 컨테이너 안에서 서버 역할의 자격 증명으로 S3에 올리고 지운다(AWS SDK 기본 체인).
  # Docker 브리지 네트워크를 지나면 한 단계가 늘어나므로 hop 제한을 2로 둔다(1이면 컨테이너가 자격 증명을 못 받는다).
  metadata_options {
    http_endpoint               = "enabled"
    http_tokens                 = "required"
    http_put_response_hop_limit = 2
  }

  # 하드웨어 장애 때 같은 인스턴스 ID·EIP로 복구된다.
  maintenance_options {
    auto_recovery = "default"
  }

  tags = {
    Name = "tripagora-api"
    Role = "api"
  }

  # AMI나 준비 스크립트를 바꿔도 plan이 서버를 몰래 갈아 끼우지 않게 한다.
  # 바꾼 것을 반영하려면 사람이 -replace 로 교체한다(terraform apply -replace=aws_instance.api).
  lifecycle {
    ignore_changes = [ami, user_data]
  }
}

# 서버를 바꿔도 EIP는 남고 연결만 다시 만든다. 그래서 도메인·GitHub Secret(EC2_HOST)을 고칠 일이 없다.
resource "aws_eip_association" "api" {
  instance_id   = aws_instance.api.id
  allocation_id = aws_eip.api.id
}
