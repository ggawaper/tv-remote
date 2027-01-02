# Сборка и проверка

[К основному руководству](../README.md) · [Релизы](https://github.com/ggawaper/tv-remote/releases)

## Проверить загрузку

Скачайте файл `SHA256SUMS.txt` и нужный APK или ZIP из одного выпуска. В PowerShell из папки загрузки выполните команды ниже. Сравните результат с соответствующей строкой в файле. При несовпадении не устанавливайте файл.

```powershell
Get-FileHash .\TVRemote-0.12.0.apk -Algorithm SHA256
Get-Content .\SHA256SUMS.txt
```

Проверить подпись можно утилитой apksigner из Android SDK Build Tools.

```powershell
apksigner verify --verbose --print-certs TVRemote-0.12.0.apk
```

## iOS и iPadOS

Выпуск содержит готовый IPA для arm64. Его контрольную сумму проверяйте до подписи. Исходный код iOS в публичную сборку не входит. [Установка на устройство](ios.md).

## Подготовить сборку Android

Нужны Git, JDK 17 или 21, Android SDK Platform 34 и Build Tools 34.0.0. В комплекте Gradle Wrapper 8.7. При первом запуске нужен доступ к репозиториям Gradle, Google и Maven Central. Для Windows с SDK в стандартной папке и java в PATH:

```powershell
git clone https://github.com/ggawaper/tv-remote.git
Set-Location tv-remote
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
.\gradlew.bat assembleDebug
```

В Linux и macOS задайте ANDROID_HOME и выполните `./gradlew assembleDebug`. Можно открыть корневой проект в Android Studio.

| Результат | Путь |
|---|---|
| Пульт | `build/outputs/apk/debug/TVRemote-debug.apk` |
| Приёмник | `receiver/build/outputs/apk/debug/receiver-debug.apk` |

Отладочные сборки подписываются локальным ключом разработчика. Не добавляйте ключи, пароли, файлы окружения или local.properties в Git. При обновлении на устройстве должны совпадать идентификатор приложения и подпись.

## Запуск без сборки Android

Установите Node.js 24 LTS. В Windows запустите `Start-TV.cmd` или выполните `node bridge/start.mjs` из корня проекта. Сторонние npm-пакеты не требуются. Мост отдаёт файлы из `pwa/docs`. Приёмник включает эти же файлы при сборке APK.

## Тесты

В PowerShell из корня проекта с JDK и Node.js в PATH:

```powershell
node --check pwa/docs/app.js
node tests/profiles.mjs
node --test --test-isolation=none bridge/test.mjs
New-Item -ItemType Directory -Force build/ir-test | Out-Null
javac -encoding UTF-8 -d build/ir-test src/main/java/app/remote/living/IrCodes.java tests/IrTest.java
java -ea -cp build/ir-test app.remote.living.IrTest
```

Тесты проверяют работу со списком ТВ, формирование ИК-сигналов, кнопки и сопряжение моста на имитациях протоколов. Они не подтверждают совместимость конкретной модели телевизора.

## Структура

- `src/` — Android-пульт, обнаружение, LG webOS, Bluetooth и ИК.
- `receiver/src/` — служба специальных возможностей, локальный HTTP-сервер и помощник указателя.
- `shared/` — протоколы Android TV и обмена с приёмником.
- `pwa/docs/` — веб-интерфейс и ресурсы.
- `bridge/` — локальный сервер, адаптеры и тесты.
- `tests/` — проверка ИК-кодов и сохранённых адресов.

В Android-сборке используются OkHttp 3.14.9, Okio 1.17.2 и protobuf-java 3.25.8. Версии зафиксированы в Gradle. Лицензии сторонних компонентов принадлежат их авторам.
