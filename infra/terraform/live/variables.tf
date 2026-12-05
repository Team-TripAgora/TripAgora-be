# 값은 live/terraform.tfvars 에 둔다 (gitignore). 틀은 terraform.tfvars.example.

variable "ssh_public_key" {
  description = "서버 접속·배포에 쓰는 SSH 공개 키 한 줄(ssh-ed25519 ...). 비공개 키는 레포·상태에 두지 않는다"
  type        = string

  validation {
    condition     = can(regex("^ssh-ed25519 [A-Za-z0-9+/=]+", var.ssh_public_key))
    error_message = "ssh-ed25519 공개 키 한 줄을 넣어야 한다(.pub 파일 내용)."
  }
}

variable "ssh_allowed_cidrs" {
  description = "22번 포트를 열어 줄 주소 범위. GitHub Actions 접속 IP가 계속 바뀌어 기본은 전체이고, 로그인은 키로만 된다"
  type        = list(string)
  default     = ["0.0.0.0/0"]
}

variable "image_bucket_name" {
  description = "이미지 버킷 이름. 앱이 돌려주는 이미지 주소(https://{버킷}.s3.ap-northeast-2.amazonaws.com/images/...)에 그대로 보인다. 전 세계에서 하나뿐이어야 한다"
  type        = string
  default     = "tripagora-images"
}

variable "budget_limit_usd" {
  description = "월 예산(USD). 크레딧을 빼기 전 사용액 기준"
  type        = number
  default     = 50
}

variable "budget_emails" {
  description = "예산 알림을 받을 이메일 주소"
  type        = list(string)

  validation {
    condition     = length(var.budget_emails) > 0
    error_message = "예산 알림을 받을 이메일을 하나 이상 넣어야 한다."
  }
}
