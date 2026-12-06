# RingGuard

If you're hard of hearing, a ringtone that's been knocked down by a stray button press (or a phone stuck on vibrate) means missed calls, and you usually don't find out until later.

RingGuard sits in the background and keeps an eye on the ringtone volume. If it drops below the level you set, it turns it back up. If the phone ends up on silent or vibrate, it switches it back to normal. If it can't fix it for some reason (Do Not Disturb, usually), it throws up a loud, buzzy notification so you at least know.

## What it does

- Watches the ring volume all the time (reacts right away, plus a check every 15s as a backup)
- You pick the minimum level with a slider (defaults to 85%)
- Turns the volume back up automatically, or just warns you if you'd rather do it yourself
- Gets the phone out of silent/vibrate
- Big text and big buttons, green/red status so it's obvious at a glance
- Test ringtone button
- Starts itself again after a reboot

## Install

No Play Store build. Build it yourself:

```
./gradlew assembleDebug
adb install app/build/outputs/apk/debug/app-debug.apk
```

Needs Android 8.0 or newer.

Open the app, hit **Start protecting my ringtone**, allow notifications. If you want it to be able to turn off Do Not Disturb too, tap the button that asks for that permission.

## Samsung / Xiaomi / etc.

These phones love killing background apps. Go to Settings → Apps → RingGuard → Battery and set it to **Unrestricted**, otherwise it'll stop working after a while and you won't know.

Or over adb:

```
adb shell dumpsys deviceidle whitelist +com.ringguard.app
adb shell cmd appops set com.ringguard.app RUN_ANY_IN_BACKGROUND allow
```

## Heads up

It fights you if you turn the ringtone down on purpose. That's kind of the point. If you actually want it quieter, flip off the auto-restore switch or hit Stop in the notification.

Only tried it on a Galaxy A14 (Android 15) so far. Other phones should be fine, but no promises.
