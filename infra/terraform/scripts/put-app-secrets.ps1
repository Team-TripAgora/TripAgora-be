<#
.SYNOPSIS
    Trip Agora 앱 설정값 중 사람이 정하거나 가진 3개를 SSM Parameter Store에 넣는다.

.DESCRIPTION
    - ACCESS_TOKEN_EXPIRATION, REFRESH_TOKEN_EXPIRATION: 토큰 만료 시간(분, 양의 정수). 비밀이 아니라 String으로 넣고, 입력도 화면에 보인다.
    - FIREBASE_CREDENTIALS_JSON: Firebase 서비스 계정 키. -FirebaseJsonPath 로 받은 JSON 파일을 한 줄로 줄여 SecureString으로 넣는다.
      service_account JSON인지 확인한다. 값은 화면·로그에 출력하지 않는다.
      한 줄로 줄인 값은 잠깐 임시 파일에 썼다가 넣은 뒤 바로 지운다(Windows PowerShell 5.1은 따옴표가 든 값을 명령 인자로 온전히 넘기지 못한다).
    - 화면에는 파라미터 이름, 글자 수, 버전만 나온다.
    - 이미 있는 파라미터는 건너뛴다. 값을 바꿀 때만 -Overwrite 를 붙인다.

    다음은 이 스크립트가 다루지 않는다(Terraform이 만든다, infra/terraform/live):
      SECRET_KEY, AWS_S3_BUCKET, AWS_REGION (ssm_app.tf), DB_URL, DB_USERNAME, DB_PASSWORD (ssm_db.tf)

.PARAMETER Only
    일부만 넣을 때 이름을 준다. 예: -Only ACCESS_TOKEN_EXPIRATION,REFRESH_TOKEN_EXPIRATION

.PARAMETER Overwrite
    이미 있는 파라미터의 값을 바꾼다(새 버전이 생긴다).

.PARAMETER FirebaseJsonPath
    Firebase 서비스 계정 JSON 파일 경로. FIREBASE_CREDENTIALS_JSON 을 넣을 때 필요하다.

.EXAMPLE
    $env:AWS_PROFILE = "tripagora"
    powershell -ExecutionPolicy Bypass -File .\infra\terraform\scripts\put-app-secrets.ps1 -FirebaseJsonPath C:\keys\tripagora-firebase.json

.EXAMPLE
    powershell -ExecutionPolicy Bypass -File .\infra\terraform\scripts\put-app-secrets.ps1 -Only ACCESS_TOKEN_EXPIRATION -Overwrite
#>
[CmdletBinding()]
param(
    [string[]] $Only,
    [switch] $Overwrite,
    [string] $FirebaseJsonPath,
    [string] $AwsProfile = $env:AWS_PROFILE,
    [string] $Region = "ap-northeast-2",
    [string] $PathPrefix = "/tripagora/main"
)

$ErrorActionPreference = "Stop"

$AllNames = @(
    "ACCESS_TOKEN_EXPIRATION",
    "REFRESH_TOKEN_EXPIRATION",
    "FIREBASE_CREDENTIALS_JSON"
)

if ([string]::IsNullOrWhiteSpace($AwsProfile)) {
    $AwsProfile = "tripagora"
}

$Names = $AllNames
if ($Only) {
    $Requested = @($Only | ForEach-Object { $_ -split "," } | ForEach-Object { $_.Trim() } | Where-Object { $_ })
    $Unknown = @($Requested | Where-Object { $AllNames -notcontains $_ })
    if ($Unknown.Count -gt 0) {
        throw "이 스크립트가 다루지 않는 이름: $($Unknown -join ', ')"
    }
    $Names = $Requested
}

function Invoke-Aws {
    param([string[]] $Arguments)
    $output = & aws @Arguments "--profile" $AwsProfile "--region" $Region
    if ($LASTEXITCODE -ne 0) {
        throw "aws 명령이 실패했다 (종료 코드 $LASTEXITCODE)"
    }
    return $output
}

function Test-ParameterExists {
    param([string] $FullName)
    $found = Invoke-Aws @("ssm", "describe-parameters", "--parameter-filters", "Key=Name,Values=$FullName", "--query", "length(Parameters)", "--output", "text")
    return ([int]$found -gt 0)
}

function Read-Minutes {
    param([string] $Name)
    $text = (Read-Host -Prompt "$Name (분, 양의 정수)").Trim()
    if ($text -notmatch '^[1-9][0-9]*$') {
        throw "$Name 값은 양의 정수(분)여야 한다. 넣지 않았다."
    }
    return $text
}

# 서비스 계정 JSON을 읽어 확인하고 한 줄로 줄인다.
function Get-FirebaseJson {
    if ([string]::IsNullOrWhiteSpace($FirebaseJsonPath)) {
        throw "FIREBASE_CREDENTIALS_JSON 을 넣으려면 -FirebaseJsonPath 로 서비스 계정 JSON 파일 경로를 줘야 한다."
    }
    if (-not (Test-Path -LiteralPath $FirebaseJsonPath)) {
        throw "Firebase JSON 파일이 없다: $FirebaseJsonPath"
    }
    $raw = [IO.File]::ReadAllText((Resolve-Path -LiteralPath $FirebaseJsonPath).Path, [Text.Encoding]::UTF8)
    try {
        $parsed = $raw | ConvertFrom-Json
    }
    catch {
        throw "Firebase JSON 파일을 JSON으로 읽지 못했다. 넣지 않았다."
    }
    if ($parsed.type -ne "service_account" -or [string]::IsNullOrEmpty($parsed.private_key)) {
        throw "service_account JSON이 아니다. 넣지 않았다."
    }
    return ($parsed | ConvertTo-Json -Compress -Depth 10)
}

Write-Host "[put-app-secrets] 프로필 $AwsProfile, 리전 $Region, 경로 $PathPrefix"

$results = @()
foreach ($name in $Names) {
    $fullName = "$PathPrefix/$name"

    if ((Test-ParameterExists $fullName) -and -not $Overwrite) {
        Write-Host "[건너뜀] $fullName — 이미 있다 (바꾸려면 -Overwrite)"
        $results += [pscustomobject]@{ Name = $fullName; Result = "skipped" }
        continue
    }

    $tempFile = $null
    try {
        if ($name -eq "FIREBASE_CREDENTIALS_JSON") {
            $value = Get-FirebaseJson
            $type = "SecureString"
            $description = "Trip Agora Firebase service account JSON (entered by script)"
            $tempFile = [IO.Path]::GetTempFileName()
            [IO.File]::WriteAllText($tempFile, $value, (New-Object Text.UTF8Encoding($false)))
            $valueArgument = "--value=file://$tempFile"
        }
        else {
            $value = Read-Minutes $name
            $type = "String"
            $description = "Trip Agora token expiration in minutes (entered by script)"
            $valueArgument = "--value=$value"
        }

        $byteCount = [Text.Encoding]::UTF8.GetByteCount($value)
        if ($byteCount -gt 4096) {
            throw "$fullName 값이 ${byteCount}바이트로 Standard 등급 한도(4096)를 넘는다. 넣지 않았다."
        }

        $arguments = @(
            "ssm", "put-parameter",
            "--name", $fullName,
            "--type", $type,
            "--description", $description,
            $valueArgument,
            "--query", "Version",
            "--output", "text"
        )
        if ($Overwrite) {
            $arguments += "--overwrite"
        }
        else {
            $arguments += @("--tags", "Key=Project,Value=tripagora", "Key=ManagedBy,Value=script")
        }

        $version = Invoke-Aws $arguments
    }
    finally {
        if ($tempFile -and (Test-Path -LiteralPath $tempFile)) {
            Remove-Item -LiteralPath $tempFile -Force
        }
        $value = $null
    }

    Write-Host "[넣음] $fullName — $($byteCount)바이트, $type, 버전 $version"
    $results += [pscustomobject]@{ Name = $fullName; Result = "put v$version" }
}

[GC]::Collect()
Write-Host ""
Write-Host "[put-app-secrets] 끝"
$results | Format-Table -AutoSize
