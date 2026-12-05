# API 서버(EC2)의 역할. 앱 컨테이너도 이 역할의 자격 증명을 쓴다(server.tf의 hop 제한 2).
# - ECR: tripagora-be 저장소 하나에서만 이미지를 받는다.
# - SSM Parameter Store: /tripagora/main 아래 설정값만 읽는다. 복호화는 SSM을 거칠 때만.
# - S3: 이미지 버킷의 images/ 아래에 올리고 지운다(앱 ImageService). 읽기는 버킷 정책으로 누구나 된다.
# - CloudWatch Logs: 앱 로그 그룹(/tripagora/app)에 쓰기만 한다. Docker의 awslogs 드라이버가 이 역할로 쓴다.
# Session Manager 권한은 두지 않는다. 접속은 SSH 키로 한다.

data "aws_iam_policy_document" "api_server_assume" {
  statement {
    actions = ["sts:AssumeRole"]

    principals {
      type        = "Service"
      identifiers = ["ec2.amazonaws.com"]
    }
  }
}

resource "aws_iam_role" "api_server" {
  name               = "tripagora-api-server"
  description        = "Trip Agora API server - image pull, app parameters, image bucket, logs"
  assume_role_policy = data.aws_iam_policy_document.api_server_assume.json
}

data "aws_iam_policy_document" "api_server" {
  statement {
    sid       = "EcrLogin"
    actions   = ["ecr:GetAuthorizationToken"]
    resources = ["*"]
  }

  statement {
    sid = "EcrPullAppImage"
    actions = [
      "ecr:BatchCheckLayerAvailability",
      "ecr:BatchGetImage",
      "ecr:GetDownloadUrlForLayer",
    ]
    resources = [local.ecr_repository_arn]
  }

  statement {
    sid = "ReadAppParameters"
    actions = [
      "ssm:GetParameter",
      "ssm:GetParameters",
      "ssm:GetParametersByPath",
    ]
    resources = [
      "arn:aws:ssm:${local.region}:${local.account_id}:parameter${local.ssm_parameter_path}",
      "arn:aws:ssm:${local.region}:${local.account_id}:parameter${local.ssm_parameter_path}/*",
    ]
  }

  statement {
    sid       = "DecryptParametersViaSsmOnly"
    actions   = ["kms:Decrypt"]
    resources = ["*"]

    condition {
      test     = "StringEquals"
      variable = "kms:ViaService"
      values   = ["ssm.${local.region}.amazonaws.com"]
    }
  }

  statement {
    sid       = "WriteAndDeleteImages"
    actions   = ["s3:PutObject", "s3:DeleteObject"]
    resources = ["${aws_s3_bucket.images.arn}/images/*"]
  }

  statement {
    sid     = "WriteAppLogs"
    actions = ["logs:CreateLogStream", "logs:PutLogEvents"]
    resources = [
      aws_cloudwatch_log_group.app.arn,
      "${aws_cloudwatch_log_group.app.arn}:*",
    ]
  }
}

resource "aws_iam_role_policy" "api_server" {
  name   = "tripagora-api-server"
  role   = aws_iam_role.api_server.id
  policy = data.aws_iam_policy_document.api_server.json
}

resource "aws_iam_instance_profile" "api_server" {
  name = "tripagora-api-server"
  role = aws_iam_role.api_server.name
}
