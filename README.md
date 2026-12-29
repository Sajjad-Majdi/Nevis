# نویس (Nevis)

Offline Persian voice typing for Android 10 and later. A small button stays at the edge of the screen. Tap it, speak, and the text appears in the text field of the app you are in. Tap again to stop.

Speech never leaves the phone and is never saved. The internet is used once to download the speech model (38 MB), and once a day at most to ask the public list of [Sajjad Store](https://sajjad-store.ource--ode.workers.dev) for a newer version; a switch turns that off.

## How it works

- `NevisService`: an accessibility service. It holds the button (`DropView`), runs a turn, and needs no overlay permission.
- `Ear`: microphone and recognizer. The recognizer is Telegram's [TinyASR](https://huggingface.co/TelegramMessenger/TinyASR) (`tinyasr/`, Rust) behind a few JNI functions (`native-ear/`).
- `Pen`: writes into the focused field. Android 13+ uses the service's own input connection, older versions set the text of the field, and paste is the last way.
- `Models`: downloads the model, continues a broken download, and checks SHA-256.
- `Fresh`, `News`: the notice of a newer version. The flavor `site` downloads it on a tap, checks size, SHA-256, package, version and certificate (`com.sm.update`), and opens the phone's installer. The flavor `store` (Myket) only opens the app's page there.

## Build

```
bash native-ear/build.sh          # libnevisear.so, needs the Android NDK and the Rust Android targets
./gradlew :app:assembleSiteRelease :app:assembleStoreRelease
bash tools/pack.sh app/build/outputs/apk/site/release/app-site-release.apk Nevis.apk   # smaller, signed again
```

`secrets/api.properties` can hold `RELAY_URL` and `RELAY_SECRET`, a second address for the model where Hugging Face is blocked. `android/key.properties` points to the signing key. Both stay out of git.

## Licence

GPL-3.0, see `LICENSE`. TinyASR is GPL-3.0.
