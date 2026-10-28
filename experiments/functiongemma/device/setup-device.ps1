param(
    [Parameter(Mandatory=$true)][string]$Serial,
    [string]$Sdk = "$env:LOCALAPPDATA\Android\Sdk"
)
$ErrorActionPreference = 'Stop'
$repoRoot = (Resolve-Path "$PSScriptRoot\..\..\..").Path
$config = Get-Content -Raw -Encoding UTF8 "$repoRoot\experiments\functiongemma\configs\device.json" | ConvertFrom-Json
$artifact = "$repoRoot\artifacts\device-eval"
$source = "$artifact\llama.cpp"
$build = "$artifact\build"
$cmake = "$Sdk\cmake\3.22.1\bin\cmake.exe"
$ndk = "$Sdk\ndk\28.2.13676358"
function Native([scriptblock]$Command) {
    & $Command
    if ($LASTEXITCODE -ne 0) { throw "외부 명령 실패: $LASTEXITCODE" }
}
New-Item -ItemType Directory -Force -Path $artifact | Out-Null
if (!(Test-Path "$source\.git")) {
    Native { git clone --no-checkout --filter=blob:none --depth 1 https://github.com/ggml-org/llama.cpp.git $source }
    Native { git -C $source fetch --depth 1 origin $config.runtime_revision }
    Native { git -C $source checkout --detach $config.runtime_revision }
}
$revision = & git -C $source rev-parse HEAD
if ($revision -ne $config.runtime_revision) {
    throw "런타임 revision 불일치. $source 의 변경을 보존하기 위해 자동 checkout하지 않습니다. 필요한 커밋: $($config.runtime_revision)"
}
Native { & $cmake -S $source -B $build -G Ninja "-DCMAKE_MAKE_PROGRAM=$Sdk/cmake/3.22.1/bin/ninja.exe" "-DCMAKE_TOOLCHAIN_FILE=$ndk/build/cmake/android.toolchain.cmake" -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-28 -DGGML_NATIVE=OFF -DGGML_OPENMP=OFF -DGGML_LLAMAFILE=OFF -DLLAMA_OPENSSL=OFF -DLLAMA_BUILD_TESTS=OFF -DLLAMA_BUILD_TOOLS=ON -DGGML_CPU_KLEIDIAI=OFF -DCMAKE_BUILD_TYPE=Release -DBUILD_SHARED_LIBS=OFF }
Native { & $cmake --build $build --target llama-server -j 8 }
$modelPath = "$artifact\$($config.model_file)"
if (!(Test-Path $modelPath)) {
    Native { curl.exe -L --fail --output $modelPath "https://huggingface.co/$($config.model_repo)/resolve/$($config.model_revision)/$($config.model_file)" }
}
if ((Get-FileHash -Algorithm SHA256 $modelPath).Hash.ToLowerInvariant() -ne $config.model_sha256) {
    throw '모델 hash 불일치. 다운로드 상태를 확인하세요.'
}
$processNames = & adb -s $Serial shell ps -A -o NAME
if ($LASTEXITCODE -ne 0) { throw '실제 기기의 USB 디버깅 연결을 확인하세요.' }
if ($processNames -contains 'llama-server') { throw '실행 중인 서버가 있어 전송을 중지합니다. 기존 서버를 먼저 종료하세요.' }
Native { adb -s $Serial shell mkdir -p /data/local/tmp/baro-eval }
Native { adb -s $Serial push "$build\bin\llama-server" /data/local/tmp/baro-eval/llama-server }
Native { adb -s $Serial push $modelPath /data/local/tmp/baro-eval/model.gguf }
Native { adb -s $Serial push "$ndk\toolchains\llvm\prebuilt\windows-x86_64\sysroot\usr\lib\aarch64-linux-android\libc++_shared.so" /data/local/tmp/baro-eval/libc++_shared.so }
Native { adb -s $Serial shell chmod 755 /data/local/tmp/baro-eval/llama-server }
Native { adb -s $Serial forward tcp:18080 tcp:18080 }
Write-Output '전송 완료. 저장소 루트에서 계측을 포함한 start 명령을 실행하세요.'
Write-Output ".venv-functiongemma\Scripts\python.exe -X utf8 -m experiments.functiongemma.device.run --serial $Serial start --output artifacts/device-eval/startup"
