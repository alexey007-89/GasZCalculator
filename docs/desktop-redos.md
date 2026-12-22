# Настольный прототип GasZCalculator

Целевая среда первого прогона: РЕД ОС 8 x86_64 с графическим сеансом. Прототип на Swing: три вкладки, ручной ввод, расчёты локально. Android и настольная программа используют `:core`; Android-импорт фото остаётся в `:app`.

## Сборка и запуск

Нужен JDK 17 или 21 с модулем `java.desktop`. Android SDK для отдельной настольной сборки не нужен.

```sh
sh gradlew -PdesktopOnly :desktop:installDist
./desktop/build/install/gasz-desktop/bin/gasz-desktop
sh gradlew -PdesktopOnly :desktop:smoke
```

На Windows используйте `gradlew.bat` вместо `sh gradlew` и `desktop\build\install\gasz-desktop\bin\gasz-desktop.bat` для запуска.

Android собирается отдельно через `sh gradlew :app:assembleDebug` с установленным SDK. Численные проверки `sh tests/check_z_composition.sh` и GitHub Actions используют эти же файлы `:core`.

## Подготовка RPM для РЕД ОС

На чистой РЕД ОС 8 подтвердите доступность полного OpenJDK и `rpm-build` в разрешённых репозиториях: `dnf info java-17-openjdk-devel rpm-build`. Если пакет JDK в локальном зеркале назван иначе, нужен эквивалентный JDK 17/21 с Java Desktop.
Для RPM с системной Java: сформируйте `installDist`, упакуйте его через `rpmbuild` в `/opt/gasz-desktop`, добавьте команду запуска и `.desktop`-ярлык, объявите зависимость от JRE с графическими модулями. Проверяйте пакет в РЕД ОС 8 x86_64; имена пакетов графических библиотек и установку RPM на этой системе ещё нужно проверить. См. [управление RPM в РЕД ОС](https://redos.red-soft.ru/base/faq/faq-rpm-dnf/).

## Локальный Tesseract (следующий этап, не включён)

Понадобятся системный Tesseract и `rus.traineddata`. Сначала проверьте `tesseract --version` и `tesseract --list-langs`. Локальный вызов вида `tesseract passport.png stdout -l rus tsv` даёт текст с координатами; в будущем их можно нормализовать и передать тому же парсеру, который используется в Android. Фото не отправлять в сеть; путь передавать отдельным аргументом. В этом прототипе импорт изображений не реализован и Tesseract не нужен. [Документация Tesseract](https://tesseract-ocr.github.io/tessdoc/Command-Line-Usage.html).

Готовый RPM и запуск под РЕД ОС в этом изменении не заявлены.
