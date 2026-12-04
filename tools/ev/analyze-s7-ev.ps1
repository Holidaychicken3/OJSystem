param(
    [string]$Csv = "tools/ev/s7-ev-template.csv",
    [double]$LocalizationTarget = 0.70,
    [double]$FalsePositiveTarget = 0.20,
    [double]$TypeTarget = 0.70
)

# S7 EV 统计：
# 1) 定位准确率 = locatedCorrectly=1 / expectedDefectPresent=1
# 2) 误报率 = expectedDefectPresent=0 且 actualDefectPresent=1 / expectedDefectPresent=0
# 3) 类型一致率 = expectedType 与 actualType 相同的行数 / 有 expectedType 的行数
# 负责人按 s7-ev-template.csv 填写后执行：
#   powershell -File tools/ev/analyze-s7-ev.ps1 -Csv <标注文件.csv>

if (-not (Test-Path $Csv)) {
    Write-Error "找不到标注文件：$Csv"
    exit 2
}

$rows = Import-Csv $Csv | Where-Object { $_.caseId -and $_.caseId.Trim() -ne "" }
if ($rows.Count -eq 0) {
    Write-Error "标注文件没有有效行"
    exit 2
}

function AsBool([string]$value) {
    return $value -match '^(1|true|yes|y)$'
}

$expectedCount = 0
$locatedCount = 0
$negativeCount = 0
$falsePositiveCount = 0
$typeCount = 0
$typeMatchCount = 0

foreach ($row in $rows) {
    $expected = AsBool $row.expectedDefectPresent
    $actual = AsBool $row.actualDefectPresent
    if ($expected) {
        $expectedCount++
        if (AsBool $row.locatedCorrectly) { $locatedCount++ }
    } else {
        $negativeCount++
        if ($actual) { $falsePositiveCount++ }
    }
    if ($row.expectedType -and $row.actualType -and $row.expectedType.Trim() -ne "") {
        $typeCount++
        if ($row.expectedType.Trim() -eq $row.actualType.Trim()) { $typeMatchCount++ }
    }
}

function Rate([int]$numerator, [int]$denominator) {
    if ($denominator -eq 0) { return $null }
    return [Math]::Round($numerator / $denominator, 4)
}

$localization = Rate $locatedCount $expectedCount
$falsePositive = Rate $falsePositiveCount $negativeCount
$typeConsistency = Rate $typeMatchCount $typeCount

Write-Output "样本数: $($rows.Count)"
Write-Output "定位准确率: $localization ($locatedCount/$expectedCount)"
Write-Output "误报率: $falsePositive ($falsePositiveCount/$negativeCount)"
Write-Output "类型一致率: $typeConsistency ($typeMatchCount/$typeCount)"

$failed = $false
if ($null -ne $localization -and $localization -lt $LocalizationTarget) {
    Write-Output "未达标: 定位准确率 < $LocalizationTarget"
    $failed = $true
}
if ($null -ne $falsePositive -and $falsePositive -gt $FalsePositiveTarget) {
    Write-Output "未达标: 误报率 > $FalsePositiveTarget"
    $failed = $true
}
if ($null -ne $typeConsistency -and $typeConsistency -lt $TypeTarget) {
    Write-Output "未达标: 类型一致率 < $TypeTarget"
    $failed = $true
}

if ($failed) { exit 1 }
Write-Output "EV 指标达标"
exit 0
