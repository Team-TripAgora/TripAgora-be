# 앱 설정값 중 Terraform이 만드는 것. 모두 /tripagora/main/<환경 변수 이름> 이다.
# - SECRET_KEY: 적용할 때 AWS가 난수를 만들고 SSM에 write-only로만 넣는다(상태에 남지 않고, 사람도 보지 않는다).
# - AWS_S3_BUCKET, AWS_REGION: 비밀이 아니라 일반 문자열로 둔다.
#
# 사람이 정하거나 가진 값 3개는 Terraform이 관리하지 않는다. infra/terraform/scripts/put-app-secrets.ps1 로 넣는다:
#   ACCESS_TOKEN_EXPIRATION, REFRESH_TOKEN_EXPIRATION, FIREBASE_CREDENTIALS_JSON
# DB 접속 정보 3개는 ssm_db.tf.

# JWT 서명 키. 앱은 문자열의 UTF-8 바이트를 HS256 키로 쓴다(32바이트 이상이어야 한다). 64자로 만든다.
ephemeral "aws_secretsmanager_random_password" "jwt_secret" {
  password_length     = 64
  exclude_punctuation = true
  include_space       = false
}

locals {
  # 바꿀 때 1씩 올린다. 바꾸면 발급된 모든 토큰이 무효가 된다(전원 다시 로그인).
  jwt_secret_version = 1
}

resource "aws_ssm_parameter" "jwt_secret" {
  name             = "${local.ssm_parameter_path}/SECRET_KEY"
  description      = "Trip Agora JWT signing key (generated, 64 chars, write-only)"
  type             = "SecureString"
  value_wo         = ephemeral.aws_secretsmanager_random_password.jwt_secret.random_password
  value_wo_version = local.jwt_secret_version
}

resource "aws_ssm_parameter" "s3_bucket" {
  name        = "${local.ssm_parameter_path}/AWS_S3_BUCKET"
  description = "Trip Agora image bucket name"
  type        = "String"
  value       = aws_s3_bucket.images.bucket
}

resource "aws_ssm_parameter" "aws_region" {
  name        = "${local.ssm_parameter_path}/AWS_REGION"
  description = "Trip Agora AWS region for S3"
  type        = "String"
  value       = local.region
}
