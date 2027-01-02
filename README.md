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

The pictures below are illustrations; the real pages may look a little different. Their numbers match the numbered steps.

## 1. Create a Firebase project

### Create the project
Go to https://console.firebase.google.com and create a project.
1. Give it any name.
2. Turn off Google Analytics.
3. Click **Create project**.

<img src="android/app/src/main/res/drawable-nodpi/guide_project.webp" width="380" alt="Create a Firebase project: 1 project name, 2 Google Analytics off, 3 Create project">

### Add the Android app
In **Project settings**, choose **Add app**, then the Android icon.
1. Paste the package name `io.github.longhangoc.nextpult`.
2. Click **Register app**.
3. Download `google-services.json`. Skip the remaining steps.

<img src="android/app/src/main/res/drawable-nodpi/guide_app.webp" width="380" alt="Add the Android app: 1 package name, 2 Register app, 3 download google-services.json">

### Create the key
1. In **Project settings**, open **Service accounts**.
2. Click **Generate new private key**.
3. Click **Generate key** to download the key file.

<img src="android/app/src/main/res/drawable-nodpi/guide_key.webp" width="380" alt="Create the key: 1 Service accounts, 2 Generate new private key, 3 Generate key">

The key file is a secret: do not send it to anyone, and delete it once you have pasted it.

## 2. Deploy the Worker

[![Deploy to Cloudflare](https://deploy.workers.cloudflare.com/button)](https://deploy.workers.cloudflare.com/?url=https://github.com/longhangoc/NextPult/tree/main/worker)

Click the button above and sign in to Cloudflare.
1. Choose your GitHub account, or connect one.
2. Paste the whole of `google-services.json` into `GOOGLE_SERVICES`.
3. Paste the whole key file into `SERVICE_ACCOUNT`.
4. Click **Create and deploy** and wait a few minutes.

<img src="android/app/src/main/res/drawable-nodpi/guide_deploy.webp" width="380" alt="Deploy: 1 Git account, 2 GOOGLE_SERVICES, 3 SERVICE_ACCOUNT, 4 Create and deploy">

The server address (ending in `workers.dev`) is in Cloudflare → Workers & Pages → your Worker.

To change them later: Cloudflare → Workers & Pages → your Worker → Settings → Variables and Secrets.

Check: `https://<worker>/config` shows `projectId`, `appId`, `apiKey` and `senderId`.

Anyone who knows the Worker address can use it, so do not publish it.

The Worker keeps an encrypted copy of each message for about a day at most. When Google stops delivering to the receiver, which happens on some phones, the app gets the messages from there instead.

**Deployed before version 1.1.2?** That inbox, and waking the receiver less often, need the new Worker code. In the repository the button made for you, replace `src/index.js` and `wrangler.jsonc` with the ones from [`worker/`](worker) and commit; keep your own `name` in `wrangler.jsonc`. Your secrets stay. Until then everything else keeps working.

## 3. Pair the two phones
1. **Receiver:** open the app, choose **Receive notifications**, then scan the code on `https://<worker>/` or type the address.
2. **Sender:** open the app, choose **Send notifications**, and scan the code shown on the receiver.
3. On the sender: grant notification access, allow background running, choose the apps to forward, and tap **Send test**.

The page at `https://<worker>/` looks like this (it is in Vietnamese). Open on another screen, scan the code (1); open on the receiver itself, tap the line of text (2).

<img src="android/app/src/main/res/drawable-nodpi/guide_connect.webp" width="380" alt="The server page: 1 QR code, 2 link that opens NextPult">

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
