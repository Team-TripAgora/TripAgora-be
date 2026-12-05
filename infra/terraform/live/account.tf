# 계정(서울 리전) 단위 기본값.

# 새로 만드는 EBS 볼륨을 모두 암호화한다(기본 키 aws/ebs). 서버 디스크도 여기에 걸린다.
resource "aws_ebs_encryption_by_default" "this" {
  enabled = true
}

# 계정의 S3 버킷에서 ACL로 공개하는 것은 막는다.
# 버킷 정책으로 공개하는 것은 막지 않는다 — 이미지 버킷의 images/* 공개 읽기가 버킷 정책이다(storage.tf).
# 그 밖의 버킷은 각자 버킷 단위 차단을 모두 켠다.
resource "aws_s3_account_public_access_block" "this" {
  block_public_acls       = true
  ignore_public_acls      = true
  block_public_policy     = false
  restrict_public_buckets = false
}
