# Curfew

Blocks apps on your Android phone at the hours you choose. Free, no account, no internet permission: nothing leaves the phone.

Curfew does not use Accessibility. Banking apps such as Nubank cut access while an app installed outside the Play Store has Accessibility on, so Curfew sees the open app through **Usage access** and covers blocked apps through **Display over other apps**.

## Install

1. On the phone, download [curfew.apk](https://github.com/jpvanacor/curfew/releases/latest/download/curfew.apk) and open it to install (or update).
2. Open Curfew and allow the two permissions it asks for: **Usage access** and **Display over other apps**.
3. If a switch is greyed out or says "Restricted setting": open **App info** for Curfew, tap **⋮** at the top right, choose **Allow restricted settings**, then try again.
4. On Xiaomi phones, in Curfew's App info: turn **Autostart** on, set **Battery saver** to **No restrictions**, and in **Other permissions** allow **Display pop-up windows while running in the background**.

Curfew shows "Blocking is on" and keeps a small notification while it works.

## Use

- **Add schedule**: a name, one or more times (each with its own days, start and end), and what to block.
  - *Only the apps I choose*: blocks the apps you pick.
  - *The whole phone, except the apps I choose*: blocks every app except the ones you allow.
- An end time before the start time ends the next day (22:00 to 07:00). The same start and end time lasts 24 hours.
- Calls, the home screen, the keyboard, alarms and Curfew itself are never blocked.
- When you open a blocked app, Curfew covers it, says until when it is blocked, and goes to the home screen.
- For games and social media there are **timed apps**: see below.

## Timed apps

For the apps you don't want to spend much time on, at any hour: games, social media, video. Open **Timed apps** on the main screen, check the list, turn the switch on.

- When you open an app on the list, Curfew covers it and asks **how long**: 5, 10, 15, 20 minutes, up to the limit you set (30 minutes to start with). "Not now" goes to the home screen, and so does Curfew after 20 seconds without an answer.
- The answer starts a session for **all the apps on the list together**. It runs on the clock, whether you stay in the app or not. With a minute left, a strip at the top says so.
- When the time is up, all the apps on the list are **blocked** for the block time (2 hours to start with). After that, the next one you open asks again.
- The first time, Curfew ticks the games, social and video apps it recognises on the phone (not WhatsApp, Telegram or SMS). Check that list before you save it: an app the phone does not label as one of those is not found, and you add it yourself.
- **Making it easier takes a day.** Taking an app off the list, more minutes, a shorter block and switching it off each start to count 24 hours after you save them. The main screen says what is waiting and since when. Anything stricter counts at once. A slip can be taken back for 10 minutes: an app you just added, or the switch you just turned on.
- A session or a block is measured by the clock that runs since the phone was switched on, so changing the phone's date or time does not end it, and does not bring a waiting rule forward. After a restart Curfew goes by date and time.
- A schedule that blocks an app comes first: inside its times the app is blocked without a question.

Versions 1.6 to 1.9 had an *allowance* inside a schedule instead (so many minutes in each of its times). It is gone. A schedule that had one is switched off, gets "(was an allowance)" in its name, and the apps it listed are put on the timed list, which stays off until you turn it on. Delete the old schedule when you have looked at it.

## Ready-made from Orders

Built from the Orders of the Day routine (version 45, December 2026), with the goal wake times (06:45 on weekdays, 07:30 on weekends) and Wednesday at the office. The office morning has no fixed time here: in Orders it is study or the gym, as you pick that day, so only Follow Orders can block it.

| Schedule | Blocks | When |
| --- | --- | --- |
| Study | The whole phone, except Orders | Mon, Tue, Thu, Fri 08:45 - 10:00 · Mon, Tue, Thu 20:20 - 20:50 · Sat, Sun 08:10 - 10:55 · Sat 16:00 - 17:30 |
| Screens off | The whole phone, except Orders | Sun to Thu 22:15 - 06:45 · Fri, Sat 23:15 - 07:30 |
| Work | Social, video and game apps found on the phone (WhatsApp, Telegram and SMS stay open) | Mon to Fri 10:00 - 11:50 and 13:00 - 19:00 |

Add them in the app under "Ready-made from Orders", then tap one to change anything.

A Study schedule added while it still came with a Wednesday morning time (08:45 - 09:00 at first, 07:25 - 08:30 for one version) loses that time by itself when Curfew starts, as long as it still has exactly the times it came with. One whose times you changed is left as it is.

## Follow Orders

With **Follow Orders** on, those three schedules stop using their fixed weekly times and run at the hours the [Orders of the Day](https://github.com/jpvanacor/orders-of-the-day) app (version 43 or later) plans for each day:

| Schedule | Runs during |
| --- | --- |
| Study | Orders' study blocks (phone in the drawer). Not the evening prep for the next day. |
| Work | Orders' work blocks. |
| Screens off | From Orders' wind-down to its alarm. |

The wake ladder, the tuning, the work timer, days off, sick days, urgent days and one-off events move those hours from day to day, and Curfew moves with them. With nothing set in Orders, they are the fixed times of the table above, plus the office morning's study.

- Orders tells Curfew each time its hours change. Curfew also asks when it starts, when it is opened and every six hours.
- Curfew takes the hours only from the Orders app itself, cuts any block at 14 hours, and uses hours for six days. After six days without news from Orders (or without Orders on the phone), the fixed weekly times come back.
- The schedule's own times, shown when you edit it, are only that fallback. Its name, its apps and its on/off switch work as before. Your other schedules are not touched.

**With strict mode on**, a change made in Orders the same day can add a block or make one longer, never shorter: what was set for today stays. Shorter hours count from the next day. So a day marked off or sick that morning, an event added the same day, or a work timer that ends early do not free the phone that day. Made the day before, they do.

**The one block strict mode does not hold** is the office morning (Orders 45 or later). There the block after breakfast is study unless you pick the gym in Orders, that morning. Orders sends that study as a soft block: Curfew blocks the phone during it, but does not lock it, and Settings stays open. Pick the gym in Orders, which is never blocked, and the phone is free at once for the workout. If a late alarm leaves no room for the gym, there is nothing to pick and that study is held like any other.

Follow Orders can be switched off whenever no schedule that follows it is running in strict mode.

## Strict mode

With strict mode on, while a schedule runs you can't:

- edit, turn off or delete that schedule;
- turn strict mode off;
- open Settings or the app installer (so Curfew can't be stopped, lose its permissions or be uninstalled). Calls, alarms and quick settings still work.

Changing the phone's date or time does not end a block early. You can still add new schedules and edit the ones that are not running. Updates to Curfew install only when no strict block is running.

**With timed apps**, strict mode can't be turned off from the moment you answer "how long?" until the block after that session ends, and Settings and the app installer are locked while that block runs. During the session, and whenever nothing is running, Settings is open: there Curfew can be stopped or lose its permissions, in strict mode too. Without strict mode Settings is open during the block as well.

Times that cover the whole week with no gap would hold a schedule for good. The editor asks before saving one.

## Limits

- Curfew checks the open app about twice a second while a block runs or the timed apps are on, so a blocked or timed app can show for a moment before it is covered.
- A timed app is the app Android reports as opened last. A video that plays on in a small window over another app, or sound that plays on after you left the app, is not stopped by the question or the block.
- Notifications from blocked apps still arrive.
- Restarting the phone in safe mode turns off all downloaded apps, Curfew included. That is the way out in an emergency.

## Build

Every push to `main` runs the unit tests, builds the signed APK and publishes it as a release (GitHub Actions, `.github/workflows/android.yml`). The unit tests are the rules (schedules, Follow Orders, timed apps) and `ScreensTest`: the real screens and watcher on a simulated phone ([Robolectric](https://robolectric.org), which runs Android's own code on the JVM). It taps through the screens, answers the timed apps' question, and lets the watcher cover and uncover apps as the clock moves. The signing key is in the repository on purpose, so every build can update the last one: this is a personal sideloaded app.

Two more things are run by hand, without a phone:

- `tests/follow/run.sh`: Follow Orders end to end. The app's real rules run against a fake phone whose clocks, storage and Orders app the simulation controls (a day in strict mode, restarts, a changed clock). It needs a JDK, the SDK's `android.jar` and an `org.json` jar.
- `tests/screens/run.sh`: the build's `ScreensTest` without the Android build tools. It needs a JDK 21, the SDK's `android.jar` and Robolectric (the script says how to fetch it).
