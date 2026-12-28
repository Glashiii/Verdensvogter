# Verdensvogter

Android-приложение для создания фэнтези-миров с картами, метками и глоссарием.

## Запуск приложения

Открой корень проекта в Android Studio, дождись синхронизации Gradle и запусти модуль `app` на эмуляторе. Для сборки нужны Android SDK 37 и JDK 25 для Gradle. Локальные миры работают сразу. Изображения для демо есть в папке `test-maps`.

## Запуск облачных сохранений

Запусти Podman Desktop или `podman machine start`. Выполни команды из корня проекта в PowerShell 7. Если `.env` уже настроен, используй его.

```powershell
if (-not (Test-Path .env)) {
    $rsa = [System.Security.Cryptography.RSA]::Create(2048)
    try {
        @(
            "AUTH_DB_PASSWORD=$([guid]::NewGuid().ToString('N'))"
            "BACKUP_DB_PASSWORD=$([guid]::NewGuid().ToString('N'))"
            "JWT_PRIVATE_KEY=$([Convert]::ToBase64String($rsa.ExportPkcs8PrivateKey()))"
            "JWT_PUBLIC_KEY=$([Convert]::ToBase64String($rsa.ExportSubjectPublicKeyInfo()))"
        ) | Set-Content -LiteralPath .env -Encoding ascii
    } finally {
        $rsa.Dispose()
    }
}

if (-not (Test-Path build/standalone-auth/.git)) {
    git clone https://github.com/Glashiii/spring-auth-ms.git build/standalone-auth
}
git -C build/standalone-auth checkout --detach 74dc8db3acdaea6ca1a08eb73add84d0781ce001
podman compose -f compose.yaml -f compose.auth-source.yaml up --build -d
```

Для запущенного эмулятора настрой проброс портов и открой вкладку **«Облако»** в debug-сборке.

```powershell
$adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
& $adb devices
& $adb -s emulator-5554 reverse tcp:8080 tcp:8080
& $adb -s emulator-5554 reverse tcp:8082 tcp:8082
```

Подставь номер своего эмулятора из вывода `adb devices`. На вкладке **«Облако»** можно создать аккаунт, войти и сохранить открытый мир.
