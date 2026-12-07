# 격리 컨테이너 member-stripe-mysql 의 member_stripe 만 갱신한다. 공유 Dev·Prod 에는 연결하지 않는다.
$ErrorActionPreference = "Stop"
$repo = Split-Path -Parent $PSScriptRoot
Set-Location $repo

function Read-LocalValue([string]$key) {
    $path = Join-Path $repo ".env.stripe.local"
    if (-not (Test-Path $path)) {
        return ""
    }
    foreach ($line in [System.IO.File]::ReadAllLines($path)) {
        if ($line.StartsWith("#") -or $line.Trim().Length -eq 0) {
            continue
        }
        $prefix = $key + "="
        if ($line.StartsWith($prefix)) {
            return $line.Substring($prefix.Length).Trim()
        }
    }
    return ""
}

function Hide-Secrets([string]$text) {
    if ([string]::IsNullOrEmpty($text)) {
        return ""
    }
    $hidden = [regex]::Replace($text, "acct_[A-Za-z0-9]+", "[account]")
    return [regex]::Replace($hidden, "sk_(test|live)_[A-Za-z0-9]+", "[secret]")
}

$accountId = Read-LocalValue "STRIPE_TEST_CONNECTED_ACCOUNT_ID"
if ($accountId -notmatch "^acct_[A-Za-z0-9]+$") {
    Write-Output "mapping skipped: connected account id is not set"
    exit 0
}

$memberUuid = Read-LocalValue "STRIPE_TEST_MEMBER_UUID"
$email = Read-LocalValue "STRIPE_TEST_MEMBER_EMAIL"
$passwordHash = Read-LocalValue "STRIPE_TEST_MEMBER_PASSWORD_HASH"
if ($memberUuid -notmatch "^[0-9a-fA-F-]{36}$" -or [string]::IsNullOrWhiteSpace($email) -or [string]::IsNullOrWhiteSpace($passwordHash)) {
    Write-Output "mapping skipped: designated member is incomplete"
    exit 1
}

$cnf = Join-Path $repo "scripts\.local\client.cnf"
if (-not (Test-Path $cnf)) {
    Write-Output "mapping skipped: isolated database client file is missing"
    exit 1
}
docker cp $cnf member-stripe-mysql:/tmp/client.cnf | Out-Null

$sql = @"
INSERT INTO member (member_uuid, email, nickname, preferred_language, status)
SELECT '$memberUuid', '$email', 'stripeOnboard', 'ko', 'ACTIVE'
WHERE NOT EXISTS (SELECT 1 FROM member WHERE member_uuid = '$memberUuid');
INSERT INTO member_credential (member_uuid, password_hash)
SELECT '$memberUuid', '$passwordHash'
WHERE NOT EXISTS (SELECT 1 FROM member_credential WHERE member_uuid = '$memberUuid');
INSERT INTO member_stripe_account (member_uuid, stripe_account_id)
SELECT '$memberUuid', '$accountId'
WHERE NOT EXISTS (
    SELECT 1 FROM member_stripe_account
    WHERE member_uuid = '$memberUuid' OR stripe_account_id = '$accountId'
);
"@

$errorFile = Join-Path $repo "scripts\.local\link-error.txt"
$sql | docker exec -i member-stripe-mysql mysql --defaults-extra-file=/tmp/client.cnf --batch member_stripe 2> $errorFile
if ($LASTEXITCODE -ne 0) {
    Write-Output ("mapping failed: " + (Hide-Secrets ((Get-Content $errorFile -Raw) -replace "\s+", " ")))
    exit 1
}

$check = "SELECT CASE WHEN stripe_account_id = '$accountId' THEN 'same-account' ELSE 'other-account' END FROM member_stripe_account WHERE member_uuid = '$memberUuid';"
$state = $check | docker exec -i member-stripe-mysql mysql --defaults-extra-file=/tmp/client.cnf --batch --skip-column-names member_stripe 2> $errorFile
if ($state -eq "same-account") {
    Write-Output "mapping ready"
    exit 0
}
Write-Output "mapping skipped: designated member already has another account"
exit 1
