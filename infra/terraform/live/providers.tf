provider "aws" {
  region = "ap-northeast-2"

  default_tags {
    tags = {
      Project   = "tripagora"
      ManagedBy = "terraform"
      Stack     = "live"
    }
  }
}
