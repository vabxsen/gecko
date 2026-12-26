# Gecko

**Any AI model. Your own key.**

Gecko is a native Android chat app for AI models. Paste an API key and it finds a model that really answers, then you can start chatting. There's no Gecko account: chats, keys and settings are saved on your phone, and messages go only to the AI service you connect.

[**Download the latest APK**](https://github.com/vabxsen/gecko/releases/latest) · Android 8.0 or later

## Features

**Connecting**

- Works with **OpenAI, Anthropic, Google Gemini, OpenRouter, DeepSeek, Kimi and NVIDIA NIM**, or any other OpenAI-compatible server.
- Tests each key with a real reply before using it, and explains what to do when something fails.
- Keep several keys and switch between them.

**Chatting**

- Replies appear as they're written, with formatted text, tables, highlighted code and diagrams.
- Attach a photo, or a PDF, text or Markdown file, and ask about it.
- Speak your message, or have a reply read aloud.
- Edit a message, regenerate a reply, or stop one halfway.
- Unsent messages are saved as drafts.
- Search, pin and rename conversations, and export them as Markdown.

**Looks**

- Light, dark and system themes, with colours that can match your wallpaper.

## Privacy

- API keys are encrypted with a key held in Android's Keystore.
- Conversations are stored on the phone. There's no Gecko account.
- Messages go to the AI service you connected, under your own key. That service's prices, limits and privacy terms apply.

## Limits for documents

One attachment per message, up to 10 MB, 100 PDF pages and 40,000 characters. Scanned PDFs without selectable text and password-protected PDFs can't be read; for a scan, attach a photo instead.

## Build it

You need Android Studio, or JDK 17 or later with the Android SDK (API 36).

```bash
git clone https://github.com/vabxsen/gecko.git
cd gecko
sh ./gradlew assembleDebug
```

On Windows, use `gradlew.bat assembleDebug`. The APK is saved in `app/build/outputs/apk/debug`.

## How it's built

Kotlin, Jetpack Compose, Material 3, Hilt, Room, DataStore and OkHttp, split into modules:

| Folder | What's inside |
| --- | --- |
| `app` | The app itself and its navigation |
| `feature` | The chat and settings screens |
| `domain` | The rules, independent of Android's screens |
| `core` | Shared parts: AI services, database, key storage, Markdown and design |

## License

[MIT](LICENSE)

---

Made by [Vaibhav Sen](https://vabxsen.vercel.app)
