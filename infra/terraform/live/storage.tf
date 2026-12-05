# 이미지 버킷. 앱이 images/{uuid}.{확장자} 로 올리고, S3 객체 주소를 그대로 앱에 돌려준다.
# 그래서 images/ 아래만 누구나 읽을 수 있게 버킷 정책으로 연다. 목록 보기·쓰기·지우기는 서버 역할만 한다(iam_server.tf).

resource "aws_s3_bucket" "images" {
  bucket = var.image_bucket_name

  tags = {
    Name = "tripagora-images"
  }
}

resource "aws_s3_bucket_ownership_controls" "images" {
  bucket = aws_s3_bucket.images.id

  rule {
    object_ownership = "BucketOwnerEnforced"
  }
}

resource "aws_s3_bucket_server_side_encryption_configuration" "images" {
  bucket = aws_s3_bucket.images.id

  rule {
    apply_server_side_encryption_by_default {
      sse_algorithm = "AES256"
    }
  }
}

# ACL 공개는 막고, 버킷 정책 공개(아래 images/* 읽기)만 허용한다.
resource "aws_s3_bucket_public_access_block" "images" {
  bucket = aws_s3_bucket.images.id

  block_public_acls       = true
  ignore_public_acls      = true
  block_public_policy     = false
  restrict_public_buckets = false
}

# 업로드가 중간에 끊겨 남은 조각은 하루 뒤 지운다. 버전 관리는 켜지 않는다(지운 이미지는 바로 사라진다).
resource "aws_s3_bucket_lifecycle_configuration" "images" {
  bucket = aws_s3_bucket.images.id

  rule {
    id     = "abort-incomplete-uploads"
    status = "Enabled"

    filter {}

    abort_incomplete_multipart_upload {
      days_after_initiation = 1
    }
  }
}

data "aws_iam_policy_document" "images" {
  statement {
    sid       = "PublicReadImages"
    actions   = ["s3:GetObject"]
    resources = ["${aws_s3_bucket.images.arn}/images/*"]

    principals {
      type        = "*"
      identifiers = ["*"]
    }
  }
}

resource "aws_s3_bucket_policy" "images" {
  bucket = aws_s3_bucket.images.id
  policy = data.aws_iam_policy_document.images.json

  # 공개 정책은 계정·버킷 단위 차단 설정이 먼저 바뀐 뒤에야 들어간다.
  depends_on = [
    aws_s3_account_public_access_block.this,
    aws_s3_bucket_public_access_block.images,
  ]
}
