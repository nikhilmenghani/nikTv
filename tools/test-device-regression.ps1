param([Parameter(Mandatory = $true)][string]$Serial,
    [ValidatePattern('^[a-zA-Z0-9_.$#,-]+$')][string]$TestClass,
    [switch]$SkipBuild, [switch]$SkipInstall, [hashtable]$InstrumentationArguments = @{},
    [string]$ApkOutputRoot = 'app/build-regression/outputs/apk',
    [string]$ArtifactDirectory = 'D:\workspace\ai\niktv-validation\device-regression')
$ErrorActionPreference = 'Stop'
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
Push-Location $repoRoot
$rotationSettings = @{}
function Read-RotationSetting([string]$Name) {
    $value = (& adb -s $Serial shell settings get system $Name | Out-String).Trim()
    if ($LASTEXITCODE -ne 0 -or ($value -ne 'null' -and $value -notmatch '^\d+$')) { throw "Could not read $Name" }
    return $value
}
try {
    $deviceState = (& adb -s $Serial get-state | Out-String).Trim()
    if ($LASTEXITCODE -ne 0 -or $deviceState -ne 'device') { throw 'Select an actually connected, authorized ADB device.' }
    $api = [int]((& adb -s $Serial shell getprop ro.build.version.sdk | Out-String).Trim())
    if ($api -lt 29) { throw 'The full suite includes scoped MediaStore cleanup tests and requires API 29 or newer.' }
    $features = (& adb -s $Serial shell pm list features | Out-String)
    if ($features -match 'android.software.leanback' -and !$TestClass) {
        throw 'Select TV-compatible cases with -TestClass. Do not run the phone/tablet rotation suite on TV.'
    }
    foreach ($name in 'user_rotation','accelerometer_rotation') { $rotationSettings[$name] = Read-RotationSetting $name }
    New-Item -ItemType Directory -Path $ArtifactDirectory -Force | Out-Null
    $runName = "$(Get-Date -Format 'yyyyMMdd-HHmmss')-$($Serial -replace '[^a-zA-Z0-9_-]','_')"
    $rotationSettings | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $ArtifactDirectory "$runName-display-before.json")
    if (!$SkipBuild) {
    & .\gradlew.bat :app:assembleDebug :app:assembleDebugAndroidTest -PregressionBuild=true -PskipLocalGithubToken=true --offline
    if ($LASTEXITCODE -ne 0) { throw 'Regression build failed.' }
    }
    $metadata = Get-Content -LiteralPath (Join-Path $ApkOutputRoot 'debug/output-metadata.json') -Raw | ConvertFrom-Json
    $testMetadata = Get-Content -LiteralPath (Join-Path $ApkOutputRoot 'androidTest/debug/output-metadata.json') -Raw | ConvertFrom-Json
    if ($metadata.applicationId -ne 'com.nikhil.niktv.regression' -or $testMetadata.applicationId -ne 'com.nikhil.niktv.regression.test') {
        throw 'Refusing to install APKs outside the isolated regression packages.'
    }
    $abi = (& adb -s $Serial shell getprop ro.product.cpu.abi | Out-String).Trim()
    foreach ($entry in @(@{ Metadata=$metadata; Base=(Join-Path $ApkOutputRoot 'debug') },
        @{ Metadata=$testMetadata; Base=(Join-Path $ApkOutputRoot 'androidTest/debug') })) {
        $outputs = @($entry.Metadata.elements | Where-Object { $_.filters.value -contains $abi -or $_.type -eq 'SINGLE' })
        if (!$outputs.Count -and $Serial -match '^emulator-\d+$' -and $abi -eq 'x86_64') {
            $outputs = @($entry.Metadata.elements | Where-Object { $_.type -eq 'UNIVERSAL' })
        }
        if ($outputs.Count -ne 1) { throw 'Expected exactly one current APK matching the device ABI.' }
        $apk = Join-Path $entry.Base $outputs[0].outputFile
        $hash = Get-FileHash -LiteralPath $apk -Algorithm SHA256
        $hash | Format-List | Out-File -Append (Join-Path $ArtifactDirectory "$runName-sha.txt")
        if ($SkipInstall) {
            $paths = @(& adb -s $Serial shell pm path $entry.Metadata.applicationId)
            if ($LASTEXITCODE -ne 0 -or $paths.Count -ne 1) { throw 'Expected exactly one installed base APK.' }
            $installed = ([string]$paths[0]).Trim() -replace '^package:', ''
            if ($installed -notmatch '^/data/app/[a-zA-Z0-9_./+=~-]+/base\.apk$') { throw 'Unexpected installed APK path.' }
            $installedHash = (& adb -s $Serial shell sha256sum $installed | Out-String).Trim().Split(' ')[0]
            if ($LASTEXITCODE -ne 0 -or $installedHash -ne $hash.Hash) { throw 'Installed APK differs from current metadata. Reinstall without -SkipInstall.' }
        } else {
            & adb -s $Serial install -r $apk
            if ($LASTEXITCODE -ne 0) { throw 'Isolated APK installation failed.' }
        }
    }
    $instrumentArgs = @('-s',$Serial,'shell','am','instrument','-w','-e','listener','com.nikhil.niktv.ui.AuditAutomationListener')
    if ($TestClass) { $instrumentArgs += @('-e','class',$TestClass) }
    foreach ($entry in $InstrumentationArguments.GetEnumerator() | Sort-Object Key) {
        if ($entry.Key -notmatch '^[a-zA-Z0-9_]+$' -or [string]$entry.Value -notmatch '^[a-zA-Z0-9_.:/,#-]+$') {
            throw 'Instrumentation arguments must contain simple names and values.'
        }
        $instrumentArgs += @('-e',[string]$entry.Key,[string]$entry.Value)
    }
    $instrumentArgs += 'com.nikhil.niktv.regression.test/androidx.test.runner.AndroidJUnitRunner'
    $result = (& adb @instrumentArgs | Out-String)
    Write-Output $result
    $result | Set-Content -LiteralPath (Join-Path $ArtifactDirectory "$runName.log")
    if ($LASTEXITCODE -ne 0 -or $result -notmatch '(?m)^OK \(\d+ tests?\)' -or $result -match 'FAILURES|INSTRUMENTATION_FAILED|Process crashed') {
        throw 'Device regressions did not pass. Do not commit based on the build alone.'
    }
} finally {
    try {
        # Host-side recovery also runs if the instrumented app crashes before
        # its Kotlin finally/listener can execute. Unfreeze alone is insufficient.
        foreach ($name in 'user_rotation','accelerometer_rotation') {
            if (!$rotationSettings.ContainsKey($name)) { continue }
            $value = $rotationSettings[$name]
            if ($value -eq 'null') { & adb -s $Serial shell settings delete system $name | Out-Null }
            else { & adb -s $Serial shell settings put system $name $value }
            if ($LASTEXITCODE -ne 0 -or (Read-RotationSetting $name) -ne $value) { throw "Display restoration failed for $name. Stop device tests." }
        }
        if ($rotationSettings.Count -gt 0) {
            $rotationSettings | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $ArtifactDirectory "$runName-display-restored.json")
            & adb -s $Serial shell dumpsys window | Select-String 'mRotation=|mUserRotationMode=' |
                Out-File -LiteralPath (Join-Path $ArtifactDirectory "$runName-display-restored.txt")
        }
    } finally { Pop-Location }
}
