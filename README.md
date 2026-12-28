# SWAG

Музыкальный плеер для Android. Контакт в Telegram — [@bogdas_h](https://t.me/bogdas_h).

Пакет Android — `com.bogdash.swag`. Для установки рядом с оригинальным приложением используется отдельный идентификатор. При запуске SWAG проверяет [GitHub Releases](https://github.com/SosnovskiyBogdan/SWAG/releases), если автопроверка включена. Установку подтверждает пользователь.

[Скачать 10.8.0](https://github.com/SosnovskiyBogdan/SWAG/releases/download/v10.8.0/SWAG-10.8.0.apk) · [Все APK и инструкция](apk/)

## SWAG Connect и Яндекс Станция

Скажите «Алиса, включи Bluetooth». В SWAG откройте «Настройки → Воспроизведение → SWAG Connect» и выберите колонку в настройках Android. При необходимости переключите вывод мультимедиа на Станцию. Музыку воспроизводит телефон, поэтому он должен оставаться рядом.

На Станции Лайт 2 можно управлять воспроизведением голосом. Просьба включить музыку может переключить источник на Яндекс Музыку. [Инструкция Яндекса](https://alice.yandex.ru/support/ru/station/speaker).

## Иконки и импорт
Официальная иконка SWAG теперь красная. В настройках можно выбрать хромированный знак, эквалайзер или виниловую пластинку.

В разделе «Импорт и синхронизация» выберите «Импорт» → «Яндекс Музыка» и вставьте публичную ссылку на трек, альбом или плейлист. SWAG ищет совпадения в своём каталоге. Вход в аккаунт не требуется. Аудиофайлы не переносятся.

Если ссылка недоступна в вашем регионе или плейлист закрыт, используйте «Яндекс Музыка · CSV». Подойдёт файл UTF-8 с заголовком `Название;Исполнитель` и одной строкой на трек.

Для обновления откройте карточку версии в профиле и нажмите «Проверить обновления». Установите APK поверх текущей версии.

## FLOW

На главной странице под верхней подборкой нажмите круг. Повторное нажатие ставит поток на паузу. Кнопка «Новый микс» выбирает другой исходный трек, если доступна альтернатива.

Режим «Баланс» смешивает знакомые треки и рекомендации. «Новое» отдаёт приоритет открытиям, «Любимое» начинает со знакомой музыки. Если истории ещё нет, сначала включите любой трек или выберите «Запустить FLOW» в его меню.

Для онлайн-подборки нужен доступный каталог. Без сети FLOW использует локальные файлы из доступных подборок и истории. Алгоритм не отправляет историю в дополнительный сервис.

## Сборка

Для сборки ARM64 в среде Android SDK выполните `./gradlew :app:assembleArm64FossDebug`.
Ключи подписи и локальные настройки не входят в репозиторий.

## Лицензия и происхождение

[GPL-3.0](LICENSE) · [NOTICE](NOTICE)

## These incredible projects helped Mochy a ton, check them out!

- [Mochy Music by realidkroo](https://github.com/realidkroo/Mochy-Music) — base project for SWAG.

| Project | Creator | Why |
| --- | --- | --- |
| [Vivi-music](https://github.com/vivizzz007/vivi-music) | [vivizzz007Z](https://github.com/vivizzz007Z) | What this app is based on |
| [Metrolist](https://github.com/MetrolistGroup/Metrolist) | [MetrolistGroup](https://github.com/MetrolistGroup) | Base framework |
| [ArchiveTune](https://github.com/rukamori/ArchiveTune) | [Rukamori](https://github.com/rukamori) | Design and inspiration |
| [Monochrome](https://github.com/monochrome-music/monochrome) ([website](https://monochrome.st)) | [monochrome-music](https://github.com/monochrome-music) | FLAC streams |
| [AutoEq](https://autoeq.app) |  | Equalizer database |
| [InnerTubeX](https://github.com/MetrolistGroup/innertubex) | [MetrolistGroup](https://github.com/MetrolistGroup) | YouTube stream extraction library |
| [Kurl](https://github.com/johnshields/kurl) | [John Shields](https://github.com/johnshields) | Default link resolver for sharing to different apps |
| [Redomi](https://github.com/acszo/Redomi) | [acszo](https://github.com/acszo) | Finding songs across streaming services |

### Lyrics APIs Mochy uses

| Project | Creator | Why |
| --- | --- | --- |
| [SimpMusic](https://github.com/maxrave-dev/SimpMusic) | [maxrave-dev](https://github.com/maxrave-dev) |
| [LRCLib](https://github.com/tranxuanthang/lrclib) ([website](https://lrclib.net/)) | [tranxuanthang](https://github.com/tranxuanthang) |
| [lrc.red](https://lrc.red) |  | Word-timed lyrics |
| [LyricsPlus](https://github.com/ibratabian17/LyricsPlus) | [Ibra Al Tabian](https://github.com/ibratabian17) |
| [Better Lyrics API](https://github.com/better-lyrics/api) | [Boidushya](https://github.com/boidushya) |
| [Unison Lyrics](https://github.com/better-lyrics/unison) | [Boidushya](https://github.com/boidushya) |
