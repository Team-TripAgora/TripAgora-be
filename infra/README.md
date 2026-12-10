# Trip Agora 인프라·배포

리전은 전부 **`ap-northeast-2`(서울)** 이다. 인프라는 Terraform(`infra/terraform`)으로 만들고, 앱은 main 머지 때 GitHub Actions가 배포한다.

```
Route 53 (tripagora.kr)
└── api.tripagora.kr → Elastic IP → EC2 t4g.small (arm64, Amazon Linux 2023)
                                     ├─ nginx (TLS 종단, WebSocket 프록시)
                                     └─ tripagora-be 컨테이너 (127.0.0.1:8080, 관리 포트 8081)
                                            │                 │
                  RDS MySQL 8.4 db.t4g.micro (비공개)      S3 이미지 버킷 (images/* 공개 읽기)
```

| 경로 | 내용 |
| --- | --- |
| `infra/terraform/bootstrap` | Terraform 상태 버킷 (한 번만 적용) |
| `infra/terraform/live` | 네트워크·서버·DB·버킷·ECR·IAM·SSM·DNS·예산·로그 |
| `infra/terraform/scripts/put-app-secrets.ps1` | 사람이 정하는 앱 설정값을 Parameter Store에 넣는 스크립트 |
| `infra/nginx/tripagora.conf` | 서버 nginx 설정 (서버를 만들 때 한 번 복사됨) |
| `infra/deploy-remote.sh`, `infra/deploy-env.py` | 서버에서 도는 배포 스크립트 (이미지 안 `/app/deploy`에 들어감) |
| `Dockerfile`, `docker-compose.yml` | 앱 이미지와 운영 compose |
| `.github/workflows/deploy.yml`, `rollback.yml` | 배포·되돌리기 워크플로 |
| `.github/scripts/deploy-over-ssh.sh` | 워크플로가 서버에 SSH로 배포 명령을 보내는 스크립트 |

---

## 1. 배포 흐름

```
main 머지 (또는 Actions → Deploy → Run workflow)
 → GitHub Actions (arm64 러너): OIDC로 배포 역할(tripagora-github-deploy)을 받음
 → 이 커밋의 이미지가 ECR에 없으면 bootJar → Docker 이미지(태그 = 커밋 SHA) → ECR 푸시
   (있으면 빌드하지 않고 그 이미지를 쓴다 — ECR 태그는 덮어쓸 수 없다)
 → SSH로 서버 접속 (호스트 키는 EC2_KNOWN_HOSTS로 고정)
 → 서버: 인스턴스 역할로 ECR 로그인 → 이미지 받기 → 이미지 안 /app/deploy 꺼내기 → deploy-remote.sh
     1. Parameter Store /tripagora/main → /opt/tripagora/.env (운영 yml의 ${이름}이 모두 있는지 확인)
     2. docker compose up
     3. 8081 /actuator/health 가 healthy 될 때까지 대기 (최대 5분)
     4. 실패하면 마지막 성공 배포(.env·compose)로 되돌리고 워크플로를 실패로 끝냄
```

- 인프라 코드(`infra/terraform/**`)만 바뀐 머지는 배포하지 않는다.
- 손으로 실행하면 main의 최신 커밋을 배포한다. main이 아닌 브랜치를 고르면 배포 작업을 건너뛴다(배포 역할은 main만 믿는다).
- 워크플로가 꺼져 있던 동안의 머지는 켜도 다시 돌지 않는다. 켠 뒤 손으로 실행한다.
- 배포와 되돌리기는 한 번에 하나만 돈다(`concurrency: production-deploy`).
- 워크플로 로그는 공개다. 서버 출력은 요약만 찍고 비밀값·앱 로그는 찍지 않는다.
- 앱 로그: CloudWatch Logs `/tripagora/app`(14일), 또는 서버에서 `docker logs --tail 200 tripagora-be`.
- 배포 기록: 서버 `/opt/tripagora/deploy-history.log`.

### GitHub Secrets

| 이름 | 값 |
| --- | --- |
| `AWS_DEPLOY_ROLE_ARN` | Terraform이 만든 배포 역할 ARN (`aws iam get-role --role-name tripagora-github-deploy --query Role.Arn`) |
| `EC2_HOST` | 서버 EIP |
| `EC2_USERNAME` | `ec2-user` |
| `EC2_PRIVATE_KEY` | 서버 SSH 비공개 키 전체 |
| `EC2_KNOWN_HOSTS` | `<EIP> ssh-ed25519 <서버 호스트 공개 키>` 한 줄 (2-5에서 지문을 대조한 키) |

main 보호 규칙의 필수 검사는 `test`(`.github/workflows/test.yml`)다. 배포 워크플로는 테스트를 다시 돌리지 않는다.

---

## 2. 처음 구축

### 2-1. 준비

1. 관리용 IAM 사용자(관리자 권한, MFA)로 AWS CLI 로그인. AWS CLI 2.32 이상:
   ```powershell
   aws login --profile tripagora
   aws sts get-caller-identity --profile tripagora   # 계정 번호를 꼭 확인한다
   ```
2. Terraform 1.11 이상.
3. SSH 키 한 쌍:
   ```powershell
   ssh-keygen -t ed25519 -f "$env:USERPROFILE\.ssh\tripagora-ec2" -C "tripagora-ec2"
   ```
   비공개 키는 저장소·채팅·문서에 두지 않는다.

### 2-2. 상태 버킷 (`bootstrap`)

처음에는 버킷이 없어 로컬 상태로 만든 뒤 상태를 버킷으로 옮긴다.

```powershell
$env:AWS_PROFILE = "tripagora"
cd infra/terraform/bootstrap
# 로컬 상태로 임시 적용: backend 를 local 로 덮는 파일을 만든다
Set-Content backend_override.tf "terraform {`n  backend `"local`" {}`n}"
terraform init
terraform apply                      # 출력 state_bucket 을 기록
# infra/terraform/backend.hcl (gitignore) 에:  bucket = "<state_bucket>"
Remove-Item backend_override.tf
terraform init -migrate-state -force-copy -backend-config=../backend.hcl
Remove-Item terraform.tfstate*       # 상태는 이제 버킷에 있다
```

### 2-3. 서비스 인프라 (`live`)

1. `live/terraform.tfvars.example`을 `live/terraform.tfvars`로 복사해 SSH 공개 키·예산 알림 메일을 넣는다(gitignore).
2. 적용:
   ```powershell
   cd infra/terraform/live
   terraform init -backend-config=../backend.hcl
   terraform plan -out=live.tfplan
   terraform apply live.tfplan
   ```
   RDS 생성에 10분쯤 걸린다. 서버는 첫 부팅 때 Docker·nginx·certbot을 설치하고, DNS가 EIP를 가리키면 인증서까지 발급한다(`/var/log/tripagora-bootstrap.log`).
3. 기존 Route 53 영역의 다른 레코드(메일·랜딩)는 Terraform이 건드리지 않는다. `api` A 레코드만 만든다.

### 2-4. 앱 설정값

Terraform이 넣는 값(6개): `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `SECRET_KEY`, `AWS_S3_BUCKET`, `AWS_REGION`. DB 비밀번호와 JWT 키는 AWS가 만든 난수를 write-only로 넣어 상태 파일에 남지 않는다.

사람이 넣는 값(3개):

```powershell
powershell -ExecutionPolicy Bypass -File .\infra\terraform\scripts\put-app-secrets.ps1 -AwsProfile tripagora -FirebaseJsonPath <서비스 계정 키 JSON>
```

- `ACCESS_TOKEN_EXPIRATION`, `REFRESH_TOKEN_EXPIRATION`: 분 단위 정수
- `FIREBASE_CREDENTIALS_JSON`: Firebase 콘솔 → 프로젝트 설정 → 서비스 계정 → 새 비공개 키. 넣은 뒤 JSON 파일은 지운다

확인(이름만): `aws ssm get-parameters-by-path --path /tripagora/main --query "Parameters[].Name" --profile tripagora` → 9개.

### 2-5. 첫 SSH 접속과 호스트 키 고정

1. 서버 호스트 키 지문을 AWS에서 확인한다:
   ```powershell
   aws ec2 get-console-output --instance-id <인스턴스 ID> --latest --profile tripagora --query Output --output text | Select-String "SSH HOST KEY" -Context 0,3
   ```
2. 접속해 지문이 같을 때만 `yes`:
   ```powershell
   ssh -i "$env:USERPROFILE\.ssh\tripagora-ec2" ec2-user@api.tripagora.kr
   ```
3. 서버에서 `sudo tail -3 /var/log/tripagora-bootstrap.log` → 마지막 줄 `끝`.
4. `~/.ssh/known_hosts`의 `api.tripagora.kr ssh-ed25519 …` 줄에서 호스트 이름을 EIP로 바꾼 한 줄이 `EC2_KNOWN_HOSTS`다.

### 2-6. GitHub 설정

1. 1절의 Secrets 5개를 넣는다.
2. Settings → Branches → main 보호 규칙: Require status checks → `test`.
3. Actions → "Deploy" 워크플로가 꺼져 있으면 켠다(Enable workflow). 그 전에 머지된 커밋이 있으면 Run workflow로 배포한다.

---

## 3. 첫 배포 뒤 확인

| 확인 | 방법 |
| --- | --- |
| 워크플로 | Actions → Deploy 성공, 마지막 줄 `배포 성공` |
| HTTPS | `https://api.tripagora.kr/swagger-ui.html` 200, 서버 주소가 `https://` |
| 포트 | 밖에서 8080·8081·3306 접속 안 됨. 22번은 키로만 (`ssh -o PubkeyAuthentication=no …` 가 거부되어야 함) |
| DB | 서버에서 컨테이너 로그에 오류 없음, 지역·태그 기본 데이터가 들어감 |
| 이미지 | 업로드한 이미지 주소가 `https://<버킷>.s3.ap-northeast-2.amazonaws.com/images/...` 로 열림 |

---

## 4. 운영 절차

### 4-1. 되돌리기

배포가 실패하면 서버가 직전 성공 배포로 자동으로 되돌린다. 그보다 더 예전으로 가야 할 때:

Actions → **Rollback** → Run workflow (branch `main`) → `image_tag`에 되돌릴 커밋 SHA 40자. ECR에는 최근 이미지 10개만 남는다.

### 4-2. 설정값 바꾸기

- 사람이 넣는 값: `put-app-secrets.ps1 -Only <이름> -Overwrite`
- JWT 키: `live/ssm_app.tf`의 `jwt_secret_version`을 1 올려 적용(모든 사용자가 다시 로그인한다)
- DB 비밀번호: `live/database.tf`의 `db_password_version`을 1 올려 적용(RDS와 Parameter Store가 함께 바뀐다)

Parameter Store 값은 배포 때 `.env`로 만들어지므로, 바꾼 뒤 다시 배포해야 앱에 반영된다: Actions → **Deploy** → Run workflow (branch `main`). 이미지는 이미 있으므로 빌드 없이 같은 이미지로 다시 배포된다.

### 4-3. nginx 설정을 바꿨을 때

`infra/nginx/tripagora.conf`를 고쳐 머지해도 서버에는 반영되지 않는다. 서버 파일에는 certbot이 넣은 443 블록이 있어 저장소 파일과 다르다.

```bash
sudo cp /etc/nginx/conf.d/tripagora.conf ~/tripagora.conf.bak   # conf.d 밖에 백업
sudoedit /etc/nginx/conf.d/tripagora.conf                       # 바뀐 부분만 넣는다. listen 443·ssl_* 줄은 그대로
sudo nginx -t && sudo systemctl reload nginx
# 문제가 있으면: sudo cp ~/tripagora.conf.bak /etc/nginx/conf.d/tripagora.conf && sudo systemctl reload nginx
```

### 4-4. SSH 키 바꾸기

1. 새 키 한 쌍을 만든다(2-1).
2. 지금 키로 접속해 서버의 `~/.ssh/authorized_keys`에 새 공개 키를 **추가**하고, 새 키로 접속되는지 확인한다.
3. `live/terraform.tfvars`의 `ssh_public_key`를 새 공개 키로 바꿔 적용한다. 키 페어 자원만 다시 만들어지고 서버는 그대로다(실행 중인 서버의 키는 2에서 바꿨다).
4. GitHub Secret `EC2_PRIVATE_KEY`를 새 비공개 키로 바꾼다.
5. 서버 `authorized_keys`에서 옛 공개 키 줄을 지운다.

지금 키를 잃어 접속할 수 없으면: EC2 콘솔 → 인스턴스 → 연결 → EC2 Instance Connect(퍼블릭 IP, 22번이 열려 있어야 함)로 들어가 2부터 한다.

### 4-5. 서버를 다시 만들어야 할 때

user data는 서버를 처음 만들 때만 돈다. 서버를 다시 만들면(`terraform apply -replace=aws_instance.api`) 호스트 키가 바뀌므로 2-5를 다시 하고 `EC2_KNOWN_HOSTS`를 바꾼다. EIP와 DNS는 그대로다.

### 4-6. 비용

월 예산 알림(`tripagora-monthly`, 크레딧 차감 전 사용액 기준)이 설정 금액의 50·80·100%와 예측 100%에서 메일로 온다. RDS·EC2를 멈추거나 지울 때는 `terraform destroy` 전에 RDS 삭제 방지(`deletion_protection`)를 먼저 끈다.
