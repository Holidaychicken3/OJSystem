#requires -RunAsAdministrator
<#
.SYNOPSIS
  Prepare an isolated JRE copy and a Windows Firewall outbound block rule for the S4 judge sandbox.

.DESCRIPTION
  1. Generate a minimal runtime with jlink (java.base + jdk.unsupported).
  2. Create an outbound block rule for that runtime's bin\java.exe.
  3. Verify the rule points to the sandbox java.exe and print SANDBOX_READY.

  Administrator privileges are required. Without the rule the judge refuses to execute
  student code and returns SANDBOX_NOT_READY.

.EXAMPLE
  powershell -ExecutionPolicy Bypass -File scripts\sandbox-setup.ps1
#>
param(
    [string]$JdkHome = $env:JAVA_HOME,
    [string]$SandboxJre = (Join-Path $env:USERPROFILE ".ojsystem\sandbox-jre"),
    [string]$RuleName = "OJS-SANDBOX-OUTBOUND",
    [switch]$Force
)

$ErrorActionPreference = "Stop"

function Assert-Administrator {
    $principal = New-Object Security.Principal.WindowsPrincipal(
        [Security.Principal.WindowsIdentity]::GetCurrent())
    if (-not $principal.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)) {
        throw "Administrator privileges are required."
    }
}

function Resolve-JdkHome {
    param([string]$Candidate)
    if ($Candidate -and (Test-Path (Join-Path $Candidate "bin\jlink.exe"))) {
        return $Candidate
    }
    $java = Get-Command java -ErrorAction SilentlyContinue
    if ($java) {
        $previous = $ErrorActionPreference
        $ErrorActionPreference = "Continue"
        $settings = & $java.Source -XshowSettings:properties -version 2>&1
        $ErrorActionPreference = $previous
        $line = $settings | Select-String -Pattern "java.home ="
        if ($line) {
            $javaHome = ($line -replace ".*java.home = ", "").Trim()
            if (Test-Path (Join-Path $javaHome "bin\jlink.exe")) {
                return $javaHome
            }
        }
        $candidate = Split-Path (Split-Path $java.Source -Parent) -Parent
        if (Test-Path (Join-Path $candidate "bin\jlink.exe")) {
            return $candidate
        }
    }
    foreach ($root in @("C:\Program Files\Java", "D:\Program Files\Java",
                        "C:\Program Files\Eclipse Adoptium", "D:\Program Files\Eclipse Adoptium")) {
        if (Test-Path $root) {
            $found = Get-ChildItem $root -Directory -ErrorAction SilentlyContinue |
                Where-Object { Test-Path (Join-Path $_.FullName "bin\jlink.exe") } |
                Select-Object -First 1
            if ($found) {
                return $found.FullName
            }
        }
    }
    return $null
}

Assert-Administrator

$JdkHome = Resolve-JdkHome -Candidate $JdkHome
if (-not $JdkHome) {
    throw "Cannot locate a JDK with jlink. Pass -JdkHome <path>."
}

$jlink = Join-Path $JdkHome "bin\jlink.exe"
$javac = Join-Path $JdkHome "bin\javac.exe"
if (-not (Test-Path $jlink)) {
    throw "jlink not found: $jlink"
}
if (-not (Test-Path $javac)) {
    throw "javac not found: $javac"
}

if (Test-Path $SandboxJre) {
    if (-not $Force) {
        Write-Host "Sandbox JRE already exists: $SandboxJre (use -Force to rebuild)"
    } else {
        Write-Host "Removing old runtime: $SandboxJre"
        Remove-Item -Recurse -Force $SandboxJre
    }
}

if (-not (Test-Path $SandboxJre)) {
    $parent = Split-Path $SandboxJre -Parent
    New-Item -ItemType Directory -Force -Path $parent | Out-Null
    Write-Host "Generating sandbox JRE: $SandboxJre"
    & $jlink --add-modules java.base,jdk.unsupported --strip-debug --no-header-files `
        --no-man-pages --output $SandboxJre
    if ($LASTEXITCODE -ne 0) {
        throw "jlink failed with exit code $LASTEXITCODE"
    }
}

$sandboxJava = Join-Path $SandboxJre "bin\java.exe"
if (-not (Test-Path $sandboxJava)) {
    throw "Sandbox JRE does not contain java.exe: $sandboxJava"
}

Write-Host "Configuring firewall rule: $RuleName"
Remove-NetFirewallRule -DisplayName $RuleName -ErrorAction SilentlyContinue | Out-Null
New-NetFirewallRule -DisplayName $RuleName -Direction Outbound -Program $sandboxJava `
    -Action Block -Profile Any -Enabled True | Out-Null

$rule = Get-NetFirewallRule -DisplayName $RuleName -ErrorAction SilentlyContinue
if (-not $rule) {
    throw "Failed to create firewall rule: $RuleName"
}
$program = @($rule | Get-NetFirewallApplicationFilter).Program
if (-not ($program -contains $sandboxJava)) {
    throw "Firewall rule does not point to the sandbox java.exe: $program"
}

Write-Host ""
Write-Host "Sandbox JRE : $SandboxJre"
Write-Host "Sandbox java: $sandboxJava"
Write-Host "Firewall    : $RuleName -> $sandboxJava"
Write-Host "SANDBOX_READY"
