# NextPult

**English** · [Tiếng Việt](README.vi.md)

Forward notifications from one Android phone (the sender) to another (the receiver), even when they are far apart,
and reply to messages from the receiver.

- End-to-end encrypted: only your two phones hold the key.
- No shared server: you run your own Firebase project and Cloudflare Worker, both on free tiers.
- Original app icons, searchable history, light and dark themes.
- One tap copies a one-time code.
- Dismissals sync to the receiver, incoming calls ring, and it warns you when the sender goes silent.

Both phones need Android 8 or later and Google Play services. The app is in English and Vietnamese; it follows the phone's language, and on Android 13 or later you can pick one in
**Settings → App settings → Language**.

## Install
Download the APK from [Releases](https://github.com/longhangoc/NextPult/releases/latest) on both phones.
Later versions can be installed from inside the app: **Settings** → **Update app**.

The receiver has a step-by-step guide for the setup below: **Settings → Server setup guide**.

## 1. Create a Firebase project
1. Go to https://console.firebase.google.com and create a project (Google Analytics is not needed).
2. Add an **Android** app with the package name `io.github.longhangoc.nextpult` and download `google-services.json`.
3. Project settings → **Service accounts** → **Generate new private key**, and download the key file.

<!-- Screenshots needed: create project, add Android app, generate key -->

The key file is a secret: do not send it to anyone, and delete it once you have pasted it.

## 2. Deploy the Worker

[![Deploy to Cloudflare](https://deploy.workers.cloudflare.com/button)](https://deploy.workers.cloudflare.com/?url=https://github.com/longhangoc/NextPult/tree/main/worker)

Paste the contents of the two files into:
- `GOOGLE_SERVICES`: `google-services.json`
- `SERVICE_ACCOUNT`: the key file

<!-- Screenshots needed: Deploy form, Variables and Secrets page -->

To change them later: Cloudflare → Workers & Pages → your Worker → Settings → Variables and Secrets.

Check: `https://<worker>/config` shows `projectId`, `appId`, `apiKey` and `senderId`.

Anyone who knows the Worker address can use it, so do not publish it.

The Worker keeps an encrypted copy of each message for about a day at most. When Google stops delivering to the receiver, which happens on some phones, the app gets the messages from there instead.

**Deployed before version 1.1.2?** That inbox, and waking the receiver less often, need the new Worker code. In the repository the button made for you, replace `src/index.js` and `wrangler.jsonc` with the ones from [`worker/`](worker) and commit; keep your own `name` in `wrangler.jsonc`. Your secrets stay. Until then everything else keeps working.

## 3. Pair the two phones
1. **Receiver:** open the app, choose **Receive notifications**, then scan the code on `https://<worker>/` or type the address.
2. **Sender:** open the app, choose **Send notifications**, and scan the code shown on the receiver.
3. On the sender: grant notification access, allow background running, choose the apps to forward, and tap **Send test**.

<!-- Screenshots needed: role choice, QR code on the receiver, sender screen -->

If notification access is greyed out (Android 13+): App info → ⋮ → **Allow restricted settings**.

## Xiaomi, Oppo, Vivo
These phones often kill background apps. In App info, turn on **Autostart**, set the battery to **No restrictions**,
then lock the app in the recent apps screen. Chinese ROMs also need **Basic Google services** turned on.

## Limitations
- Images in notifications are not forwarded.
- Calls ring on the receiver but cannot be answered there.
- Replying works when the original app offers a reply button and the notification is still on the sender.
- Android 15 and later may hide one-time codes from third-party apps.
- If the receiver gets a new pairing code, the sender has to scan it again.

## Development
```
cd worker && npm ci && npm test
cd android && ./gradlew testDebugUnitTest assembleDebug
```

## License
[MIT](LICENSE)
