# tripagora.kr 호스팅 영역은 Terraform 밖에서 만들었다(도메인 연결·메일·랜딩 페이지와 함께).
# 영역과 그 안의 메일(MX·SPF·DKIM·DMARC)·랜딩(Amplify) 레코드는 읽기만 하고 건드리지 않는다.
# Terraform이 만드는 것은 api 레코드 하나뿐이다.
data "aws_route53_zone" "main" {
  name         = local.root_domain
  private_zone = false
}

# 앱 API 주소. 서버의 EIP를 가리킨다.
resource "aws_route53_record" "api" {
  zone_id = data.aws_route53_zone.main.zone_id
  name    = local.api_domain
  type    = "A"
  ttl     = 300
  records = [aws_eip.api.public_ip]
}
