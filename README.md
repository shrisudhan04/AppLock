# StrictFocus (Kotlin + Jetpack Compose)

Starter implementation for voluntary app blocking on Android. It persists an absolute session expiry in Preferences DataStore, offers app selection, checks Accessibility/overlay/Device Admin status, and returns to Home when a selected package is detected.

## Build
1. Open the project in Android Studio (JDK 17).
2. Let Gradle sync.
3. Build > Build APK(s), or run `gradlew.bat assembleRelease` (the release build scrolls much more smoothly than the debug build).
4. APK: `app/build/outputs/apk/release/app-release.apk`.

## Enable
1. Launch StrictFocus.
2. Tap Accessibility Service and enable StrictFocus in Android Accessibility settings.
3. Tap More (at the bottom right), then Settings, and turn on everything under Blocking, above all No battery limits and (on iQOO, vivo, Xiaomi, Oppo, OnePlus, Huawei) Auto-start. Without them the phone can freeze StrictFocus and end a block early.
4. Select apps, choose a duration, and slide to block. Hold an app to schedule a block. The sessions at the top (Work, Study, Sleep, or your own) and the round + in the menu also start a block with a slide. Times are set by scrolling.

## How a block is kept
- `StrictFocusAccessibilityService` reports the app in front at once; `FocusGuardService` (foreground service, only while something is blocked or has a daily limit) checks it every second with usage access. Both go through `BlockEnforcer`.
- `FocusClock` counts with the time since the phone started, so changing the clock does not end a block.
- `BootReceiver` continues blocks after a restart, an update or when the phone closed the app.

- Weekly plans, daily limits and focus rounds (`Plans.kt`, `FocusRounds.kt`) become the same kind of block, so a running one can't be ended either. Daily limits need usage access and keep `FocusGuardService` running.

The look is Onedesk's as it is on a phone: colors in `Theme.kt`; buttons, tabs, switches, pop-ups and messages in `Onedesk.kt`; the menu and its hop in `MainActivity.kt`; icons in `Lucide.kt` (Lucide, ISC License). Fonts: Fraunces and Onest (SIL Open Font License 1.1).

## Updates
StrictFocus looks at this repository's latest GitHub release when it opens (at most twice a day) and from Settings › About StrictFocus. To publish one: raise `versionCode` and `versionName`, build the release APK on the computer whose debug key signed the installed app, then:

```
gh release create v1.2.0 StrictFocus-android.apk --title "StrictFocus 1.2.0" --notes "What changed"
```

The tag must be `v` plus `versionName`. An APK signed with another key is refused, so keep a copy of `~/.android/debug.keystore`.

## Device Owner mode
Device Owner is an Android enterprise provisioning state, not a normal permission. For test devices only, factory reset the device and provision StrictFocus as Device Owner using Android's documented provisioning workflow. Verify `DevicePolicyManager.isDeviceOwnerApp(packageName)` in app. This starter detects Device Owner status but does not apply kiosk/lock-task restrictions; those policies require a separate explicitly provisioned DPC/kiosk configuration and a safe exit/recovery plan.

## Prevent uninstall
Settings › Uninstall protection › **Prevent uninstall** (1.5.0; all the time since 1.6.0). Once it and Device admin are on, the accessibility service closes the screens that would remove StrictFocus, block or no block: the uninstall question, its App info page (Uninstall, Force stop, Clear storage), the Device admin page and the Accessibility page. Device Admin stops a plain uninstall. `FocusGuardService` keeps running with a notification so the phone doesn't freeze the guard. Turning it off takes 24 hours, can be cancelled with another tap, and waits for a running block to end. Changing the phone's clock doesn't shorten the wait unless the phone is also restarted. It reads English screens only, and can't stop safe mode or a factory reset. Code: `UninstallGuard.kt`.

## Turning Accessibility back on
Some phones (iQOO's i Manager) switch the accessibility service off. Since 1.7.0 StrictFocus turns it on again within a few seconds, block or no block, and goes on trying until the service really runs, if it was given this permission once from a computer with USB debugging:

```
adb shell pm grant com.strictfocus android.permission.WRITE_SECURE_SETTINGS
```

The permission lasts until the app is uninstalled. After a force stop it works again once StrictFocus is opened. It also undoes switching it off by hand; to stop that, take the permission away with `adb shell pm revoke` and the same names. Code: `AccessibilityKeeper.kt`.

## Payment apps
Google Pay and super.money don't accept a running accessibility service. With the permission above and usage access, StrictFocus switches its own off when one of them opens and on again within a few seconds after the user leaves it, which it reads from the usage history (`UsageFront.kt`). An alarm every 20 seconds helps on phones that freeze it meanwhile. Meanwhile `FocusGuardService` still covers blocked apps every second; Prevent uninstall's page guard rests until then. The apps are listed in `PaymentPause.kt`.

## Important limitations
- Accessibility-based app blocking is best-effort; event delivery, activity launches, and latency are not guaranteed.
- Device Admin is not the same as Device Owner and only makes force-stopping and uninstalling harder.
- SYSTEM_ALERT_WINDOW lets the block screen open while accessibility is off.
- A reboot preserves expiry data, but the user may need to re-enable accessibility depending on OEM behavior.
- This is a baseline, not a production-certified release. Test on Android API 26–35 and OEM devices; add privacy disclosures, tests, monitoring, and Play policy review before distribution.
