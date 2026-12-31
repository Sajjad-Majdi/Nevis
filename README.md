# نویس (Nevis)

Offline voice typing in more than 70 languages, for Android 10 and later. A small button stays at the edge of the screen. Tap it, speak, and the text appears in the text field of the app you are in. Tap again to stop.

Speech never leaves the phone and is never saved. The internet is used only to download the speech model of each language you choose (31 to 42 MB).

## How it works

- `NevisService`: an accessibility service. It holds the button (`DropView`), runs a turn, and needs no overlay permission.
- `Ear`: microphone and recognizer. The recognizer is Telegram's [TinyASR](https://huggingface.co/TelegramMessenger/TinyASR) (`tinyasr/`, Rust) behind a few JNI functions (`native-ear/`).
- `Pen`: writes into the focused field. Android 13+ uses the service's own input connection, older versions set the text of the field, and paste is the last way.
- `Langs`: the languages and the packs that hold them. `python tools/packs.py` checks the table against the files themselves.
- `Models`: downloads the pack of a language, continues a broken download, checks SHA-256; several packs can stay on the phone.
- `Tongues`: the list of languages with search, download and delete. `Badge`: the small mark beside the button that changes the language.
- `Ui`: the page in Persian or English, texts in `res/values` and `res/values-fa`.
- `Consent`: says what the accessibility service reads and what for, before the phone's page for it is opened, and waits for a yes.

## Build

```
bash native-ear/build.sh          # libnevisear.so, needs the Android NDK and the Rust Android targets
./gradlew :app:assembleRelease :app:bundleRelease
bash tools/pack.sh app/build/outputs/apk/release/app-release.apk Nevis.apk   # smaller, signed again
```

`secrets/api.properties` can hold `RELAY_URL` and `RELAY_SECRET`, another address for the models where Hugging Face is blocked. The Persian model also has a copy on Google Drive, tried before that address. `android/key.properties` points to the signing key. Both stay out of git.

## Licence

GPL-3.0, see `LICENSE`. TinyASR is GPL-3.0.
