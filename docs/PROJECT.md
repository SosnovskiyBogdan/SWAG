# Карта проекта

Модуль app собирает варианты по архитектуре и источнику распространения. Для GitHub нужен universalFossRelease с оптимизацией R8. Идентификатор установки отличается от пространства имён Kotlin.

В app/src/main/kotlin/com/mochyy/mochymusic находятся экраны Compose (ui/screens), модели состояния (viewmodels), база Room (db), интеграции импорта (importer) и проверка APK (core/updater). Media3 управляет воспроизведением и загрузками. Контракты провайдеров находятся в modules/api. Перед изменением формата данных проверьте importer/transfer и совместимость старых ZIP.
