# 계정 번호는 레포에 적지 않고 로그인한 계정에서 읽는다.
data "aws_caller_identity" "current" {}

locals {
  account_id = data.aws_caller_identity.current.account_id
  region     = "ap-northeast-2"

  root_domain   = "tripagora.kr"
  api_domain    = "api.tripagora.kr"
  certbot_email = "support@tripagora.kr"

  ecr_repository_name = "tripagora-be"
  ecr_repository_arn  = "arn:aws:ecr:${local.region}:${local.account_id}:repository/${local.ecr_repository_name}"

  # 앱 설정값은 SSM Parameter Store의 이 경로 아래에 환경 변수 이름 그대로 둔다(/tripagora/main/DB_URL 등).
  # 배포 스크립트가 이 경로를 읽어 서버의 .env를 만든다.
  ssm_parameter_path = "/tripagora/main"

  app_log_group_name = "/tripagora/app"

  github_repository = "Team-TripAgora/TripAgora-be"
}
