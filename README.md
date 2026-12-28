# Verdensvogter

Android-приложение для создания фэнтези-миров с картами, метками и глоссарием.

## Запуск приложения

Открой корень проекта в Android Studio, дождись синхронизации Gradle и запусти модуль `app` на эмуляторе. Для сборки нужны Android SDK 37 и JDK 25 для Gradle. Локальные миры работают сразу. Изображения для демо есть в папке `test-maps`.

## Запуск облачных сохранений

Запусти Podman Desktop или `podman machine start`. Выполняй команды из корня проекта. Если `.env` уже настроен, используй его.

### Настройка через PowerShell 7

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

### Ручная настройка без PowerShell

1. Создай файл `.env` рядом с `compose.yaml` в любом текстовом редакторе. Задай два разных пароля для баз данных и вставь ключи JWT, каждый одной строкой Base64.

   ```dotenv
   AUTH_DB_PASSWORD=<пароль базы аккаунтов>
   BACKUP_DB_PASSWORD=<пароль базы сохранений>
   JWT_PRIVATE_KEY=<приватный ключ PKCS#8 в Base64>
   JWT_PUBLIC_KEY=<публичный ключ X.509 SubjectPublicKeyInfo в Base64>
   ```

   Если ключей ещё нет, сгенерируй пару в Bash или Git Bash с установленным OpenSSL. Первая команда вывода Base64 предназначена для `JWT_PRIVATE_KEY`, вторая — для `JWT_PUBLIC_KEY`. Вставляй только значения, без маркеров PEM и переносов строк.

   ```bash
   openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out jwt-private.pem
   openssl pkcs8 -topk8 -nocrypt -in jwt-private.pem -outform DER | openssl base64 -A
   printf '\n'
   openssl pkey -in jwt-private.pem -pubout -outform DER | openssl base64 -A
   printf '\n'
   ```

   Храни `.env` и `jwt-private.pem` локально. Приватный PEM после настройки можно удалить.

2. При первом запуске скачай сервис аккаунтов и запусти контейнеры. Эти команды подходят и для Bash, и для CMD.

   ```bash
   git clone https://github.com/Glashiii/spring-auth-ms.git build/standalone-auth
   git -C build/standalone-auth checkout --detach 74dc8db3acdaea6ca1a08eb73add84d0781ce001
   podman compose -f compose.yaml -f compose.auth-source.yaml up --build -d
   ```

3. Запусти эмулятор и пробрось оба порта. Если `adb` отсутствует в `PATH`, используй его из папки `platform-tools` Android SDK. Замени `emulator-5554` на номер своего эмулятора из первой команды.

   ```bash
   adb devices
   adb -s emulator-5554 reverse tcp:8080 tcp:8080
   adb -s emulator-5554 reverse tcp:8082 tcp:8082
   ```

   Запусти debug-сборку и открой вкладку **«Облако»**.
