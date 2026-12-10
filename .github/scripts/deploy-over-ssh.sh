#!/usr/bin/env bash
#
# 배포 워크플로(deploy.yml·rollback.yml)가 러너에서 실행한다.
# 운영 서버에 SSH로 접속해 "이 이미지로 배포"를 실행하고, 서버 출력(요약)을 그대로 보여 준다.
#
#   bash .github/scripts/deploy-over-ssh.sh <이미지 URI (…/tripagora-be:<커밋 SHA>)>
#
# 필요한 환경 변수 (값은 GitHub Secrets)
#   EC2_HOST         서버 주소(EIP)
#   EC2_USERNAME     서버 사용자(ec2-user)
#   EC2_PRIVATE_KEY  SSH 비공개 키
#   EC2_KNOWN_HOSTS  서버 호스트 키 한 줄. 이 키가 아닌 서버에는 접속하지 않는다(처음 보는 키를 받아들이지 않는다)
#
# 서버는 인스턴스 역할로 ECR에 로그인해 이미지를 받고, 그 안의 배포 파일(/app/deploy)을 꺼내
# infra/deploy-remote.sh 를 실행한다. 비밀값은 명령에 넣지 않는다. 서버가 SSM Parameter Store 에서 직접 읽는다.
set -euo pipefail

IMAGE_URI="${1:?사용법: deploy-over-ssh.sh <이미지 URI>}"
: "${EC2_HOST:?EC2_HOST 가 필요하다}"
: "${EC2_USERNAME:?EC2_USERNAME 이 필요하다}"
: "${EC2_PRIVATE_KEY:?EC2_PRIVATE_KEY 가 필요하다}"
: "${EC2_KNOWN_HOSTS:?EC2_KNOWN_HOSTS 가 필요하다}"
REGION="${AWS_REGION:-ap-northeast-2}"

# 서버 명령 줄에 그대로 들어가므로 모양을 엄격히 확인한다: <계정>.dkr.ecr.<리전>.amazonaws.com/tripagora-be:<커밋 SHA 40자>
if [[ ! "$IMAGE_URI" =~ ^[0-9]{12}\.dkr\.ecr\.[a-z0-9-]+\.amazonaws\.com/tripagora-be:[0-9a-f]{40}$ ]]; then
  echo "::error::이미지 URI 형식이 아니다(…/tripagora-be:<커밋 SHA 40자>)"
  exit 1
fi
if [[ ! "$REGION" =~ ^[a-z0-9-]+$ ]]; then
  echo "::error::AWS_REGION 형식이 아니다"
  exit 1
fi
TAG="${IMAGE_URI##*:}"

# 키와 호스트 키는 러너의 임시 폴더에만 두고 끝나면 지운다
SSH_DIR="$(mktemp -d)"
trap 'rm -rf "$SSH_DIR"' EXIT
(
  umask 077
  printf '%s\n' "$EC2_PRIVATE_KEY" | tr -d '\r' > "$SSH_DIR/key"
  printf '%s\n' "$EC2_KNOWN_HOSTS" | tr -d '\r' > "$SSH_DIR/known_hosts"
)

SSH_OPTS=(
  -i "$SSH_DIR/key"
  -o BatchMode=yes
  -o IdentitiesOnly=yes
  -o StrictHostKeyChecking=yes
  -o UserKnownHostsFile="$SSH_DIR/known_hosts"
  -o ConnectTimeout=20
  -o ServerAliveInterval=30
  -o ServerAliveCountMax=4
)

echo "서버에 배포: 이미지 ${TAG:0:12}"

# 서버에서 실행할 명령. 이미지를 받고, 배포 파일을 꺼내고, 그 커밋의 배포 스크립트를 실행한다.
# 이미지 URI 와 리전은 위에서 형식을 확인한 값이라 따옴표 안에 그대로 넣어도 안전하다.
set +e
ssh "${SSH_OPTS[@]}" "$EC2_USERNAME@$EC2_HOST" bash -s <<REMOTE
set -euo pipefail
IMAGE='$IMAGE_URI'
REGISTRY="\${IMAGE%%/*}"
STAGE=/opt/tripagora/deploy-files
aws ecr get-login-password --region '$REGION' | docker login --username AWS --password-stdin "\$REGISTRY" > /dev/null 2>&1
docker pull --quiet "\$IMAGE" > /dev/null
rm -rf "\$STAGE" && mkdir -p "\$STAGE"
CID="\$(docker create "\$IMAGE")"
docker cp "\$CID:/app/deploy/." "\$STAGE/" > /dev/null
docker rm "\$CID" > /dev/null
# 이 명령 묶음은 SSH 표준 입력으로 들어간다. 배포 스크립트가 나머지 입력을 읽지 않게 막는다
bash "\$STAGE/deploy-remote.sh" "\$IMAGE" < /dev/null
REMOTE
status=$?
set -e

if (( status != 0 )); then
  echo "::error::배포 실패 (종료 코드 $status). 위 서버 출력을 확인한다. 직전 성공 배포가 있으면 서버가 그것으로 되돌렸다"
  exit "$status"
fi
echo "배포 성공: ${TAG:0:12}"
