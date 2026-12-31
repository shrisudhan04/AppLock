# Fokus (Kotlin + Jetpack Compose)

Called StrictFocus until 2.0.0. The package is still `com.strictfocus`, so the new version installs over the old one, and backups of both can be read (`Backup.NAME`). The icon is `icon_peak.xml`: the sun above the highest peak.

Starter implementation for voluntary app blocking on Android. It persists an absolute session expiry in Preferences DataStore, offers app selection, checks Accessibility/overlay/Device Admin status, and returns to Home when a selected package is detected.

## Build
1. Open the project in Android Studio (JDK 17).
2. Let Gradle sync.
3. Build > Build APK(s), or run `gradlew.bat assembleRelease` (the release build scrolls much more smoothly than the debug build).
4. APK: `app/build/outputs/apk/release/app-release.apk`.

## Enable
1. Launch Fokus.
2. Tap Accessibility Service and enable Fokus in Android Accessibility settings.
3. Tap Settings (at the bottom right) and turn on everything under Blocking, above all No battery limits and (on iQOO, vivo, Xiaomi, Oppo, OnePlus, Huawei) Auto-start. Without them the phone can freeze Fokus and end a block early.
4. Select apps, choose a duration, and slide to block. Hold an app to schedule a block. The sessions at the top (Work, Study, Sleep, or your own) and the round + in the menu also start a block with a slide. Times are set by scrolling.

## How a block is kept
- `StrictFocusAccessibilityService` reports the app in front at once; `FocusGuardService` (foreground service, only while something is blocked or has a daily limit) checks it every second with usage access. Both go through `BlockEnforcer`.
- `FocusClock` counts with the time since the phone started, so changing the clock does not end a block.
- `BootReceiver` continues blocks after a restart, an update or when the phone closed the app.

- Weekly plans, daily limits and focus rounds (`Plans.kt`, `FocusRounds.kt`) become the same kind of block, so a running one can't be ended either. Daily limits need usage access and keep `FocusGuardService` running.

The look is "Day sky" since 2.0.0: every page begins with a sky, a sun and soft hills (`Sky.kt`), and the height of the sun means how much time is left; only on the Focus page it stands where the time of day puts it, with the moon at night. Text stands on the plain sky or on the plain ground, never on the hills. Colors, sizes and the theme (by time of day: dusk from 8 in the evening until 6, or always light or dark) are in `Theme.kt`; buttons, tabs, switches, pop-ups and messages in `Onedesk.kt` (buttons and choices are rectangles with slightly round corners, `ButtonShape` and `TileShape`; only the suns and switches are round); the eight blends to choose from under Settings › Appearance, two soft colors that run into each other, in `Blend.kt` (each hour mixes them with its own color; the articles der, die and das keep theirs); the menu, a plum dock where a gold tile slides to the open page, in `MainActivity.kt`; icons in `Lucide.kt` (Lucide, ISC License). Font: Figtree, or one of the phone's fonts chosen under Settings › Appearance (`Fonts.kt`; widgets and notifications stay Figtree) (Outfit until 2.7.1; Figtree is drawn a little heavier than its numbers, `figtreeWeight`), and Fraunces for the clock called Classic (both SIL Open Font License 1.1).

## Habits
Today › Habits keeps small daily things, each with a square for every day of the month (`Habits.kt`, `HabitViews.kt`). A habit is ticked, counted (such as 6 glasses) or filled in by itself with the time blocks ran (`Rewards.minutesByDay`). A day keeps the amount that was needed then, so a new amount only changes today and later. Days off neither count nor break the days in a row. A tap on a habit opens its months, where earlier days can be filled in. A reminder comes at the chosen time while the habit is not done; its Done button is an activity (`HabitDoneActivity`), as some phones drop broadcasts to a closed app. Habits are part of the backup.

## Updates
Fokus looks at this repository's latest GitHub release when it opens (at most twice a day) and from Settings › About Fokus. To publish one: raise `versionCode` and `versionName`, build the release APK on the computer whose debug key signed the installed app, then:

```
gh release create v1.2.0 StrictFocus-android.apk --title "Fokus 1.2.0" --notes "What changed"
```

The tag must be `v` plus `versionName`. An APK signed with another key is refused, so keep a copy of `~/.android/debug.keystore`.

## Device Owner mode
Device Owner is an Android enterprise provisioning state, not a normal permission. For test devices only, factory reset the device and provision Fokus as Device Owner using Android's documented provisioning workflow. Verify `DevicePolicyManager.isDeviceOwnerApp(packageName)` in app. This starter detects Device Owner status but does not apply kiosk/lock-task restrictions; those policies require a separate explicitly provisioned DPC/kiosk configuration and a safe exit/recovery plan.

## Prevent uninstall
Settings › Uninstall protection › **Prevent uninstall** (1.5.0; all the time since 1.6.0). Once it and Device admin are on, the accessibility service closes the screens that would remove Fokus, block or no block: the uninstall question, its App info page (Uninstall, Force stop, Clear storage), the Device admin page and the Accessibility page. Device Admin stops a plain uninstall. `FocusGuardService` keeps running with a notification so the phone doesn't freeze the guard. Turning it off takes 24 hours, can be cancelled with another tap, and waits for a running block to end. Changing the phone's clock doesn't shorten the wait unless the phone is also restarted. It reads English screens only, and can't stop safe mode or a factory reset. Code: `UninstallGuard.kt`.

## Turning Accessibility back on
Some phones (iQOO's i Manager) switch the accessibility service off. Since 1.7.0 Fokus turns it on again within a few seconds, block or no block, and goes on trying until the service really runs, if it was given this permission once from a computer with USB debugging:

```
adb shell pm grant com.strictfocus android.permission.WRITE_SECURE_SETTINGS
```

The permission lasts until the app is uninstalled. After a force stop it works again once Fokus is opened. It also undoes switching it off by hand; to stop that, take the permission away with `adb shell pm revoke` and the same names. Code: `AccessibilityKeeper.kt`.

## Payment apps
Google Pay and super.money don't accept a running accessibility service. With usage access, Fokus switches its own off when one of them opens. These apps can hide their screens from accessibility, so twice a second it also looks in the usage history (`UsageFront.kt`) instead of waiting for a message. With the permission above it is on again within a few seconds after the user leaves; without it, a notification asks to turn it on. A payment app looks for accessibility the moment it opens, just before it is off, and refuses; the invisible `AgainActivity` then puts it to the front again, so that it looks anew. Accessibility stays off for 5 seconds after leaving (not in the settings or the installer), and the accessibility page the payment app sends the user to doesn't count as leaving. An alarm every 20 seconds helps on phones that freeze it meanwhile. Meanwhile `FocusGuardService` still covers blocked apps every second; Prevent uninstall's page guard rests until then. Which apps these are is chosen under Settings › Payment apps (`PaymentPause.kt`); app stores, settings and phone managers are left out, because Fokus could be removed there while accessibility is off. While a website, Shorts or Reels is blocked, accessibility also stays on in browsers and in that app (never in Google Pay or super.money), as only it can keep them closed. Settings › Blocking › Accessibility history shows when it went off, why, and how fast it came back (`AccessibilityLog.kt`).

## Pauses, longer blocks, your reason, backup
- Focus › Pause before opening: a chosen app asks for 5 to 30 seconds of patience first, then opens for 5, 15 or 30 minutes and asks again. A pause is not a block: it can always be passed or removed. Code: `Pauses.kt`.
- A running block can be made longer in its countdown (up to 24 hours from now), never shorter.
- Settings › Your reason: a line of your own on the block and pause screens.
- Settings › Backup saves schedules, limits, pauses, groups, websites, sessions, favorites, the goal, the theme, the clock's look, your reason and the payment apps as one JSON file. Bringing it back never ends a running block, keeps a schedule that is blocking now, and switches off one that would start at once. Prevent uninstall, statistics and the running blocks themselves are not in the file. Code: `Backup.kt`.

## Websites, Shorts and Reels, and more ways to block
- Focus › Websites: an added website shows up in every list of apps and is blocked like one, with all its pages. "YouTube Shorts" and "Instagram Reels" are in those lists when their app is installed; the rest of the app stays usable. All of this is read from the screen by the accessibility service, so it rests while that is off, and a changed app or browser can need an update of `Extras.kt`. A blocked website is replaced by Google's start page in the browser.
- New block › All but these blocks every app except the chosen ones. Calls, alarms, the keyboard, the home screen and Settings always stay open. An app installed during the block isn't included.
- Focus › Daily limits can also count how often an app is opened. Coming back within a minute doesn't count again.
- The pop-ups for schedules, limits, pauses, websites, groups and sessions begin with the same sky (`DialogSky` in `PlanDialogs.kt`); in the one for a limit the sun sinks with what is already used today.
- Settings › Appearance › Black and white takes the colors away while a block runs (not for a used-up daily limit) and puts back what the phone had. It needs the permission from "Turning Accessibility back on". Code: `GrayScreen.kt`.
- Settings › Appearance › Quick Settings button opens a new block from the phone's panel. Code: `FocusTile.kt`.

## Plant, badges and ideas
- A plant in Focus insights on the Today page grows with today's goal, from a seed to a flower. Tap it to hear how far it is.
- Today › Last five weeks shows every day (tap one), Badges nine medals. Badges earned before 1.10.0 are counted without an announcement. Both count planned focus, not proven focus, and are not part of the backup.
- Without cards the block screen shows the sun going down with the time that is left. It suggests something small to do instead (tap for another idea) and says "Well done" when a block ends while it is open.
- Timer › Block apps too: a switch above the Start button that is kept; the full-screen clock follows it. Until it is chosen, ticked apps are blocked.
- Notifications are a piece of the app's sky with the sun as the badge and a live countdown; pulled open, the hills are under the text, and during a block the sun goes down behind them in eight steps (`Notices.kt`, `res/layout/note_small.xml`, `note_big.xml`). Their text is in the phone's font, as a notification can't use the app's.
- Timer › Clock shows the time of day in the chosen clock theme, also on the full screen, by the phone's own clock. Time format sets 12 or 24 hours (until one is chosen, what the phone uses) and HH:MM:SS or HH:MM (`ClockFormat`, kept in the backup); other times in the app are not changed by it. A countdown that starts takes its place until it is over (`FocusTimer.showsTime`).
- The name of every part of a page stands behind its icon on a colored tile (`CardTitle` in `TimerViews.kt`); parts that follow each other get different colors.
- Timer › Clock theme › Your own: any background and number color and one of the fonts, kept in the backup. Typewriter, Narrow and Handwritten are the phone's own fonts, so they can look different on another phone. Code: `OwnClock.kt`, `ClockFace.kt`.
- The drawings are drawn in code in the theme's colors, no picture files. Code: `Illustrations.kt`, `Badges.kt`.

## The first page
- The sky on the Focus page follows the phone's clock (`skyTime` in `Sky.kt`): the sun goes from the left at 6 in the morning over the top at noon to the right at 6 in the evening, then the moon does the same until 6. The hours are fixed, not the real sunrise of the place.
- The slider under the hills sets the length of a block (`LengthSlider` in `SunDial.kt`): in steps of 5 minutes up to two hours, which is most of the slider, then in larger ones up to 23 h 55 min. A tap on the number opens the usual lengths and the exact time. The last length is remembered.
- The chosen apps are small icons below the sessions. They, or the plus, open the list with search, favorites, groups and scheduling. Code: `SunDial.kt`.

## Play
- Holding the app icon offers the first four sessions; each opens its slide to start (`Shortcuts.kt`).
- Focus page: pull the sun down and let go to block the chosen apps. The further down, the longer; less than a short pull does nothing. With Living sky on, the sky moves as the phone is tilted and its two clouds can be popped.
- Today: "Your day" (three rings: focus, screen time, cards), "Your hill" (plant, rabbit, bird; asleep during a block), and a faint second sun for where your best day was at this hour. The race counts only days from this version on (`YourDay.kt`, `FocusStatsStore.bestByNow`).
- Block screen: the cards or timer come first; on Go to home screen the blocked app rises as a bubble to flick away. A shake drops a card with something else to do (`BlockPlay.kt`).
- Practice > Words > Say it aloud: English is shown, German is spoken. It uses the phone's speech recognition and microphone, may need internet, and doesn't change when a word comes back (`SayIt.kt`).
- Every practice has the same page (`PracticePage.kt`): a sun on its way across the top, one question, and an answer that comes up from below and stays until Next. A miss shows what was answered, what is correct and, where the comparison is certain, why (`Practice.why`, `Practice.whySentence`; the note of a sentence comes first). A round ends with the missed ones, which can be practised once more without counting again. A right word in the article sort and the timed games go on by themselves.
- Games with your own words, from Practice > Words: word match (also an icon on the block screen), build a sentence from an example, and falling words into der, die and das, and article sort (drag ten nouns into baskets) (`Games.kt`). Practice only.
- After a pause one of the switched-on tasks comes first: catch three falling words, or blow or wipe clouds away (`Blow.kt`; the microphone is only used if it was already allowed, and nothing is recorded).
- "How long" has a dial that is wound with the finger, 5 minutes for every twelfth of a turn.
- Finished blocks give scratch cards with things for the hill, a carrot per focused hour that grows the rabbit, and a stone per 5 focused minutes of today for the tower (`Rewards.kt`). Counting starts with this version.
- Settings > Play switches the bubble, the pause tasks, shaking and the living sky off (`Play.kt`). These switches are not part of the backup.

## Closing countdown

Before a blocked time or a daily limit closes the app that is open, a small window over it counts down (`Closing.kt`, `ClosingViews.kt`): a banner 5 minutes before, a small countdown in the last minute and a card in the last 10 seconds. Settings › Closing countdown has five looks (setting sun, edge line, rabbit going home, ring, German word) and Off. Once a day one extra minute can be taken.

## German flashcards
- Opening a blocked app shows a German word from Deutschly instead of the timer. Turn the card, then say how well you knew it: Hard brings the word back after 30 minutes, Medium after a day, Easy after 4 days, and each time you know it, it rests longer. A word answered Hard was forgotten: after that it starts again with 1 day, then 3, and Deutschly is told so too. At most 10 new words a day are started, counting those from Deutschly. The time left stays above the card, and the sun goes down behind it.
- A noun, or a rule about endings, first asks for its article: tap der, die or das. A wrong one, or "I don't know", counts as forgotten at once (Undo takes a slip back); after the right one you still say how well you knew the word. Settings › Flashcards › Ask for the article turns it off. It is not asked where German is shown or heard first.
- Practice › Words › Practise opens the same cards at any time, without a blocked app. Code: `WordsActivity.kt`.
- Today › Screen time shows how long the phone and each app were used, from the phone's own usage history (needs usage access). The phone forgets it after about a week, so every finished day is kept on the phone for 35 days (`ScreenTime.kt`, pages in `ScreenTimeViews.kt`). The home screen and Fokus don't count. A tap on an app shows its week, busiest hours and longest stretch, with Block now and a daily limit; a limit of about 60% of the usual time is suggested. A goal only lowers the sun; the reminder is a silent notification and keeps `FocusGuardService` running. The second widget (`ScreenWidget.kt`) shows today's total.
- Practice › Difficult words lists the words that were forgotten three times (again within ten minutes counts once), with their example and the speaker; Practise goes through each of them once. A word leaves when it is known three times in a row. Fokus counts since 2.4.0 and takes the higher count when Deutschly sends its own (`forgot`).
- The icons at the top switch between the cards and the timer, which is remembered, and open the categories and the voice. Both choices are also under Settings › Flashcards and in the backup.
- Needs Deutschly on the same phone, in a version with `FocusCardsProvider`, opened once, and signed with the same key as Fokus: only then does it hand over its words. Answers count as reviews in Deutschly. A copy of the words stays in Fokus, so cards also work while Deutschly can't start. Without words the timer shows. Code: `Flashcards.kt`, `FlashcardViews.kt`.
- The speaker on the card says the German word with the phone's own speech (Google's, for example). The last icon at the top, or Settings › Flashcards › Voice, chooses the voice; which ones there are depends on the phone, and some need internet. Code: `Speech.kt`, `SpeechViews.kt`.
- Swipe a turned card left for Hard, up for Medium or right for Easy; it takes on the color, and the phone vibrates once the swipe counts. A long text scrolls first. While it is swiped, the card says when the word returns. The words Hard, Medium and Easy below the card can be tapped instead. Undo stays in the corner of the card for 6 seconds; only then does the answer go to Deutschly.
- A noun, verb, adverb or adjective known twice in a row is asked by its sound: tap the sun to hear it, then Show the word. Without a German voice it is asked in writing.
- Settings › Flashcards: cards a day (days in a row count when the goal is reached; "Words learned" counts only words you knew, each once), English, German or mixed first, and Pronounce by itself. All of it is in the backup.
- When every word rests, Practise more goes on with the hard ones and those due soonest. Knowing a word early doesn't move its day.
- Over the word stands a small sun. With the answer it carries the article, and the sun and the sky take its color: der blue, die red, das green. Words without one article show only the text. Code: `WordScenes.kt`.
- der is blue, die red and das green, the same as in Deutschly.

## Your own sentences

Practice › Sentences imports an Excel file (columns Category, German sentence, English, Level, Note; a template can be saved from the same page) saves your own list back with Export Excel, and practises the sentences four ways (`Sentences.kt`, `SentenceViews.kt`, `Practice.kt`, `PracticeViews.kt`): Daily mix (10 questions of all kinds), Build the sentence (the English is shown, the German words are tapped into order), Fill the gap, Find the mistake (one word is swapped for a wrong one), True or false (swipe for 60 seconds whether the English fits; practice only), and Dictation (the sentence is said and typed; capitals, punctuation and ae/oe/ue/ss spellings are forgiven). Every way has rounds of 10 and ends with a score and the missed ones; the difficult sentences are asked once each, ten at most. A right one waits until all the others were seen, a missed one comes back once after 20 others, and one missed 3 times is only asked among the difficult sentences until it is right twice in a row. A right answer plays one of three short tunes (`Cheer.kt`, silent with the phone on silent); after a wrong one what differs is underlined in the answer and in the correct sentence. Dictation can be heard slower. The list and the progress are part of the backup.

## Important limitations
- Accessibility-based app blocking is best-effort; event delivery, activity launches, and latency are not guaranteed.
- Device Admin is not the same as Device Owner and only makes force-stopping and uninstalling harder.
- SYSTEM_ALERT_WINDOW lets the block screen open while accessibility is off.
- A reboot preserves expiry data, but the user may need to re-enable accessibility depending on OEM behavior.
- This is a baseline, not a production-certified release. Test on Android API 26–35 and OEM devices; add privacy disclosures, tests, monitoring, and Play policy review before distribution.
