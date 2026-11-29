param(
    [string]$NdkRoot = 'C:\Users\ElectroUndead\AppData\Local\Android\Sdk\ndk\28.2.13676358',
    [string]$Out = 'test_gesture'
)

$ErrorActionPreference = 'Stop'
$clang = Join-Path $NdkRoot 'toolchains\llvm\prebuilt\windows-x86_64\bin\clang++.exe'
$sysroot = Join-Path $NdkRoot 'toolchains\llvm\prebuilt\windows-x86_64\sysroot'
$cppRoot = 'app\src\main\cpp'
$sources = @(Get-ChildItem -Path (Join-Path $cppRoot 'src') -Filter '*.cpp' -Recurse | ForEach-Object { $_.FullName })
$sources += (Join-Path $PWD 'tools\test_gesture.cpp')

$arguments = @(
    '--target=aarch64-linux-android21',
    '-std=c++17',
    '-O2',
    '-static-libstdc++',
    "--sysroot=$sysroot",
    "-I$cppRoot\src",
    '-Wno-unused-parameter',
    '-Wno-unused-function',
    '-Wno-deprecated-declarations',
    '-o', $Out
) + $sources

& $clang @arguments
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
Write-Host "Built $Out"
