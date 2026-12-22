# Run from the repository root after docker compose build app. Requires Compose 2.24.4+.
$ErrorActionPreference = 'Stop'
$project = 'trkpo-redis-test-' + [guid]::NewGuid().ToString('N')
$override = @'
services:
  db:
    ports: !override []
  minio:
    ports: !override []
  redis:
    ports: !override []
  app:
    ports: !override ["127.0.0.1::8080"]
'@

function Invoke-TestCompose {
    $override | docker compose -p $project -f compose.yaml -f - @args
    if ($LASTEXITCODE -ne 0) { throw "Compose command failed ($($args[0]))" }
}

function Invoke-TestApi([string]$Path, [string]$Method = 'GET', $Data = $null) {
    $params = @{
        Uri = "$base$Path"
        Method = $Method
        TimeoutSec = 20
        Headers = $headers
    }
    if ($null -ne $Data) {
        $params.ContentType = 'application/json'
        $params.Body = ConvertTo-Json -InputObject $Data -Compress
    }
    Invoke-RestMethod @params
}

function Assert-TestState([string]$Name, [long]$Bytes) {
    $status = Invoke-TestApi '/actuator/health'
    $list = Invoke-TestApi '/api/folders'
    $quota = Invoke-TestApi '/api/user/storage'
    if ($status.status -ne 'UP' -or $list.totalFolders -ne 1 -or $list.folders[0].folderName -ne $Name -or
        $list.totalFiles -ne [int]($Bytes -gt 0) -or $quota.storageUsedBytes -ne $Bytes) {
        throw "Unexpected API response. Expected $Name and $Bytes bytes"
    }
}

function Get-TestCachePrefix([string[]]$Previous, [string]$Name, [long]$Bytes) {
    $deadline = (Get-Date).AddSeconds(65)
    do {
        Assert-TestState $Name $Bytes
        $keys = @(Invoke-TestCompose exec -T redis redis-cli --scan --pattern 'cloud-storage:*')
        foreach ($key in $keys) {
            if ($key -match '^(.+:)user:quota:' -and $Matches[1] -notin $Previous) {
                $prefix = $Matches[1]
                if ($keys -contains ($prefix + $listingKey)) { return $prefix }
            }
        }
        Start-Sleep -Seconds 1
    } while ((Get-Date) -lt $deadline)
    throw 'The API did not populate both Redis entries'
}

function Assert-TestCache([string]$Prefix, [string]$Name, [long]$Bytes) {
    $listing = Invoke-TestCompose exec -T redis redis-cli --raw GET ($Prefix + $listingKey)
    $quota = Invoke-TestCompose exec -T redis redis-cli --raw GET ($Prefix + $quotaKey)
    if (!$listing -or ($listing | ConvertFrom-Json).folders[0].folderName -ne $Name -or
        $quota -notlike "$($Bytes):*") { throw "Unexpected Redis data for $Name" }
}

try {
    Write-Output "Running isolated project $project"
    Invoke-TestCompose up -d --wait --wait-timeout 420 --no-build app
    if ((Invoke-TestCompose ps --services --status running) -contains 'redis') {
        throw 'Cold start unexpectedly launched Redis'
    }
    $address = Invoke-TestCompose port app 8080
    $base = "http://$address"
    $headers = @{}
    $credentials = @{email = "$project@example.test"; password = [guid]::NewGuid().ToString('N')}
    $null = Invoke-TestApi '/app/v1/auth/register' POST $credentials
    $auth = Invoke-TestApi '/app/v1/auth/login' POST $credentials
    $headers.Authorization = "Bearer $($auth.accessToken)"
    $id = (Invoke-TestApi '/app/v1/auth/me').id
    $listingKey = "folder:list:$($id):root"
    $quotaKey = "user:quota:$id"
    $folder = Invoke-TestApi '/api/folders' POST @{folderName = 'initial'}
    Assert-TestState 'initial' 0
    Write-Output 'PASS cold start, registration and folder operations without Redis'

    Invoke-TestCompose up -d --wait --wait-timeout 120 redis
    $old = Get-TestCachePrefix '' 'initial' 0
    Assert-TestCache $old 'initial' 0
    Write-Output 'PASS automatic cache activation'

    Invoke-TestCompose stop redis
    if ((Invoke-TestCompose ps --services --status running) -contains 'redis') {
        throw 'Redis is still running'
    }
    Assert-TestState 'initial' 0
    $null = Invoke-TestApi "/api/folders/$($folder.id)" PATCH @{name = 'renamed'}
    $body = "--test`r`nContent-Disposition: form-data; name=`"files`"; filename=`"probe.txt`"`r`n" +
            "Content-Type: text/plain`r`n`r`nhello`r`n--test--`r`n"
    $null = Invoke-RestMethod -Uri "$base/api/files/batch" -Headers $headers -Method POST -TimeoutSec 30 `
        -ContentType 'multipart/form-data; boundary=test' -Body $body
    Assert-TestState 'renamed' 5
    Start-Sleep -Seconds 4
    Assert-TestState 'renamed' 5
    Write-Output 'PASS health, rename, upload, listing and quota with Redis stopped'

    Invoke-TestCompose up -d --wait --wait-timeout 120 redis
    # Ensure this is a real stale snapshot, not an empty Redis after restart.
    Assert-TestCache $old 'initial' 0
    Assert-TestState 'renamed' 5
    $fresh = Get-TestCachePrefix $old 'renamed' 5
    Assert-TestCache $fresh 'renamed' 5
    Assert-TestState 'renamed' 5
    Write-Output 'PASS stale persisted entries ignored, new listing and quota cached'

    # Keep the TCP connection open but make Redis stop replying. The first failing
    # command is an eviction after a committed rename, not a read.
    Invoke-TestCompose pause redis
    try {
        $null = Invoke-TestApi "/api/folders/$($folder.id)" PATCH @{name = 'timeout'}
        Assert-TestState 'timeout' 5
    } finally {
        Invoke-TestCompose unpause redis
    }
    $recovered = Get-TestCachePrefix @($old, $fresh) 'timeout' 5
    Assert-TestCache $recovered 'timeout' 5
    Write-Output 'PASS committed rename, timeout fallback and cache recovery after Redis pause'
} catch {
    Invoke-TestCompose logs --tail 40 app
    throw
} finally {
    # Only the project with the random test name owns these containers and volumes.
    Invoke-TestCompose down --volumes
}
