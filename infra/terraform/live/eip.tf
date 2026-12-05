# 서버의 공인 IP. api.tripagora.kr 이 이 주소를 가리키고, 배포(GitHub Secret EC2_HOST·EC2_KNOWN_HOSTS)도 이 주소로 붙는다.
resource "aws_eip" "api" {
  domain = "vpc"

  tags = {
    Name = "tripagora-api"
  }
}
