#Requires -Version 7.0
param(
    [string]$BaseUrl = 'http://localhost:8080/api/v1',
    [string]$Username = 'u_test1'
)
$ErrorActionPreference = 'Stop'

function Invoke-TechFlowCheck {
    param([string]$Method, [string]$Path, $Body, [string]$Token, [int]$Status = 200, [int]$Code = 0)
    $requestId = 'req_' + [guid]::NewGuid().ToString('N').Substring(0,12)
    $headers = @{ 'X-Request-Id' = $requestId }
    if ($Token) { $headers.Authorization = "Bearer $Token" }
    $options = @{
        Uri = "$BaseUrl$Path"
        Method = $Method
        Headers = $headers
        SkipHttpErrorCheck = $true
        TimeoutSec = 15
    }
    if ($null -ne $Body) {
        $options.Body = $Body | ConvertTo-Json -Compress
        $options.ContentType = 'application/json; charset=utf-8'
    }
    $response = Invoke-WebRequest @options
    $result = $response.Content | ConvertFrom-Json
    Write-Host "$Method $Path HTTP=$($response.StatusCode) code=$($result.code)"
    if ($response.StatusCode -ne $Status -or $result.code -ne $Code -or
        $result.requestId -ne $requestId -or $response.Headers['X-Request-Id'][0] -ne $requestId -or
        $response.Content -match 'password_?hash') {
        throw "Unexpected response for $Path (requestId=$requestId)"
    }
    return $result.data
}

if (!$env:MYSQL_PASSWORD) { throw 'Load MYSQL_PASSWORD from the project environment first.' }
$password = [Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(16))
Invoke-TechFlowCheck GET /users/me $null '' 401 40101
$user = Invoke-TechFlowCheck POST /auth/register @{
    username=$Username; email="$Username@example.com"; password=$password; nickname='测试用户1'
}
$login = Invoke-TechFlowCheck POST /auth/login @{account=$Username; password=$password}
$token = $login.accessToken
if (!$token -or !$login.refreshToken -or $user.role -ne 'USER') { throw 'Login failed' }
Invoke-TechFlowCheck GET /admin/users $null $token 403 40301
$article = Invoke-TechFlowCheck POST /articles @{
    title='M1冒烟测试文章'; categoryId=1; tags=@('Java'); summary='摘要'; contentMd='# 内容'; status=1
} $token
$id = [long]$article.id
Write-Host "articleId=$id userId=$($user.userId)"
foreach ($iteration in 1..5) {
    $reaction = Invoke-TechFlowCheck POST "/articles/$id/like" $null $token
    if (!$reaction.active -or $reaction.count -ne 1) { throw 'Like count mismatch' }
}
$previous = $env:MYSQL_PWD
try {
    $env:MYSQL_PWD = $env:MYSQL_PASSWORD
    $sql = "SELECT COUNT(*), MAX(a.like_count) FROM article_like l JOIN article a ON a.id=l.article_id WHERE a.id=$id"
    $row = mysql.exe --no-defaults "--host=$env:MYSQL_HOST" "--port=$env:MYSQL_PORT" "--user=$env:MYSQL_USER" --batch --skip-column-names "--execute=$sql" $env:MYSQL_DATABASE
    if ($LASTEXITCODE -ne 0 -or $row -ne "1`t1") { throw "Database check failed: $row" }
    Write-Host "article_like rows=1 like_count=1"
} finally {
    $env:MYSQL_PWD = $previous
}
$root = Invoke-TechFlowCheck POST "/articles/$id/comments" @{content='一级评论'; parentId=0} $token
$reply = Invoke-TechFlowCheck POST "/articles/$id/comments" @{
    content='二级回复'; parentId=$root.id; replyToUserId=$user.userId
} $token
$tree = Invoke-TechFlowCheck GET "/articles/$id/comments"
if ($tree.total -ne 1 -or $tree.items[0].replies[0].id -ne $reply.id -or $reply.parentId -ne $root.id) {
    throw 'Comment tree mismatch'
}
Write-Host "root=$($root.id) reply=$($reply.id) parentId=$($reply.parentId)"
$new = Invoke-TechFlowCheck POST /auth/refresh @{refreshToken=$login.refreshToken}
Invoke-TechFlowCheck POST /auth/refresh @{refreshToken=$login.refreshToken} '' 401 40102
Invoke-TechFlowCheck POST /auth/logout $null $new.accessToken
Invoke-TechFlowCheck GET /users/me $null $new.accessToken 401 40101
Invoke-TechFlowCheck POST /auth/refresh @{refreshToken=$new.refreshToken} '' 401 40102
Write-Host 'M1 smoke PASS'
