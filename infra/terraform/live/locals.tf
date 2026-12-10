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

  # 이 저장소는 OIDC 토큰의 sub 를 불변 형식으로 발급한다: repo:<소유자>@<소유자 ID>/<저장소>@<저장소 ID>:ref:...
  # (확인: gh api repos/Team-TripAgora/TripAgora-be/actions/oidc/customization/sub → use_immutable_subject: true)
  # 숫자 ID는 이름을 바꾸거나 같은 이름으로 다시 만들어도 이어지지 않는다. ID 확인: gh api repos/Team-TripAgora/TripAgora-be --jq "[.owner.id, .id]"
  github_owner_id            = "223162436"
  github_repository_id       = "1035971475"
  github_oidc_subject_prefix = "repo:Team-TripAgora@${local.github_owner_id}/TripAgora-be@${local.github_repository_id}"
}
