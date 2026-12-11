# Память Евы 0.2.12

В 0.2.12 блокнот умеет использовать доверенную речевую модель из Мешочка Евы и распознавать запись своим локальным движком. Поддержаны GigaAM v4, GigaAM v3, GigaAM v3 с пунктуацией и Whisper Tiny. Ранее выбранные явные способы распознавания через Тень сохранены.

Распознавание длинной записи идёт частями; временные отметки фраз приблизительные, это не пословная разметка. Загрузка через внешний файл проверяет размер и контрольные суммы. Сам блокнот не получает разрешение INTERNET.

VersionCode 316 позволяет обновиться поверх тестовой 0.2.12-bag.1. Запись и прослушивание не требуют Тени; расшифровка требует совместимой модели.

## Связанные приложения

[Тень Евы](https://github.com/jeronimo701/EvaShadow) | [Мешочек Евы](https://github.com/jeronimo701/EvaBag) | [Лапки Евы](https://github.com/jeronimo701/LapkiEva)

## Интерфейс

<p align="center">
<img src="https://raw.githubusercontent.com/jeronimo701/MemoryOfShadow/v0.2.12/docs/screenshots/notes.png" width="240" alt="notes" />
<img src="https://raw.githubusercontent.com/jeronimo701/MemoryOfShadow/v0.2.12/docs/screenshots/voice-note.png" width="240" alt="voice-note" />
<img src="https://raw.githubusercontent.com/jeronimo701/MemoryOfShadow/v0.2.12/docs/screenshots/models.png" width="240" alt="models" />
</p>

APK, точные исходники и SHA256SUMS.txt находятся ниже в Assets. Старые выпуски не заменяются.

## Проверка и ограничения

Проверены подпись, обновление поверх тестовой версии и сохранение настроек на Android 15 QA. У Памяти дополнительно проверен импорт WAV и офлайн-результат с GigaAM v4 из Мешочка. Физический Honor, живой микрофон, Qwen 2B и качество перевода не проверялись. Подробности — [RELEASE-QA.md](https://github.com/jeronimo701/MemoryOfShadow/blob/v0.2.12/RELEASE-QA.md).

## Скачать

[Установить APK](https://github.com/jeronimo701/MemoryOfShadow/releases/download/v0.2.12/MemoryOfEva-0.2.12.apk)

SHA-256 APK: `d07b93f9ce8de57156d4146346d7e6af1f4c46e92db1994ddedf95b164b4c746`
