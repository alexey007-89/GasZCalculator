# Настольный прототип GasZCalculator

Целевая среда первого прогона: РЕД ОС 8 x86_64 с графическим сеансом. Прототип на Swing: три вкладки, ручной ввод и локальное распознавание фото паспорта. Android и настольная программа используют `:core`; Для фото настольная сборка использует тот же парсер, что Android, и собственный локальный движок Tesseract для Linux x86_64.

## Сборка и запуск

Нужен JDK 17 или 21 с модулем `java.desktop`. Android SDK для отдельной настольной сборки не нужен.

```sh
sh gradlew -PdesktopOnly :desktop:installDist
./desktop/build/install/gasz-desktop/bin/gasz-desktop
sh gradlew -PdesktopOnly :desktop:smoke
```


Android собирается отдельно через `sh gradlew :app:assembleDebug` с установленным SDK. Численные проверки `sh tests/check_z_composition.sh` и GitHub Actions используют эти же файлы `:core`.

## RPM с локальным Tesseract

На Linux x86_64 нужны полноценный JDK с `jpackage`, `rpm-build` и шрифты с кириллицей. Для проверки на РЕД ОС 8 используйте её разрешённые репозитории. Построение пакета:

```sh
sh gradlew -PdesktopOnly :desktop:ocrSmoke
sh tools/package-redos.sh
```

Результат — `desktop/build/rpm/*.rpm`. RPM создаётся с Java runtime. Tesseract, Leptonica и их Linux-библиотеки берутся из закреплённых пакетов JavaCPP; модель `rus.traineddata` и её лицензия — из уже используемых ресурсов Android. Отдельная установка Tesseract, загрузка языка и сеть на рабочем месте не требуются. Лицензии движка и зависимостей находятся в поставляемых JAR.

Импорт поддерживает JPEG/PNG (до пяти страниц одного паспорта). Фотографии обрабатываются в памяти. Неясные поля можно исправить вручную; до подтверждения текущий состав не меняется. HEIC и PDF не поддерживаются.

Установка для ручной проверки на РЕД ОС 8 x86_64 — `sudo dnf install ./desktop/build/rpm/ИМЯ_ПАКЕТА.rpm`; затем открыть GasZCalculator из меню. Проверку графического сеанса и установки на реальной РЕД ОС отмечайте отдельно от headless-тестов на другом Linux.
