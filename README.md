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
- A schedule can have an **allowance** instead of blocking for its whole time: see below.

## Allowance

A schedule of your own can give its apps some minutes in each of its times, for example "Instagram and YouTube, every day 19:00 - 22:15, 20 minutes". In the editor, type the minutes under **Allowance**. Empty or 0 means no allowance: blocked for the whole time.

- Inside the time the apps open as usual, and Curfew counts the time one of them is on the screen. The minutes are shared by all the apps of the schedule.
- When the minutes are used up, the apps are blocked until that time ends. Outside the schedule's times they are free and nothing is counted.
- Every time starts with the full allowance. Nothing is carried over, and two times back to back (19:00 - 20:30 and 20:30 - 22:15) are two allowances.
- To give one app minutes of its own, put it in a schedule of its own. An app that is in two schedules counts in both, and is blocked when either runs out.
- With *The whole phone, except the apps I choose*, the minutes are for everything except those apps.
- The notification and the schedule's card show what is left.
- Counted: the app in front, with the screen on and the phone unlocked. Not counted: the screen off (so music that plays on), the lock screen, and time while another schedule is blocking the app. Curfew counts the app Android reports as opened last, so a video that plays on in a small window over another app is not counted either.
- The three ready-made schedules have no allowance: they block for the whole of their times.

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

**A schedule with an allowance** is held from the start of each of its times, minutes left or not: it can't be edited, turned off or deleted until that time ends, and strict mode can't be turned off. Settings and the app installer lock only once the minutes are used up. Otherwise an allowance for the evening would lock Settings for the whole evening. The price: while minutes are left, Settings is open, and Curfew can be stopped there or the phone's clock changed.

Times that cover the whole week with no gap would hold a schedule for good. The editor asks before saving one.

## Limits

- Curfew checks the open app about twice a second while a block runs, so a blocked app can show for a moment before it is covered.
- An allowance is counted in those same looks, about 0.6 seconds apart, and the first moment of each visit to an app is not counted. What was used is written every 15 seconds: if Curfew is killed, up to 15 seconds can be given back.
- Notifications from blocked apps still arrive.
- Restarting the phone in safe mode turns off all downloaded apps, Curfew included. That is the way out in an emergency.

## Build

Every push to `main` runs the unit tests, builds the signed APK and publishes it as a release (GitHub Actions, `.github/workflows/android.yml`). The unit tests are the rules (schedules, Follow Orders, allowances) and `ScreensTest`: the real main screen, editor and watcher on a simulated phone ([Robolectric](https://robolectric.org), which runs Android's own code on the JVM). It taps through the screens, and lets the watcher count an allowance and cover an app. The signing key is in the repository on purpose, so every build can update the last one: this is a personal sideloaded app.

Two more things are run by hand, without a phone:

- `tests/follow/run.sh`: Follow Orders and allowances end to end. The app's real rules run against a fake phone whose clocks, storage and Orders app the simulation controls (a day in strict mode, restarts, a changed clock, evenings with an allowance). It needs a JDK, the SDK's `android.jar` and an `org.json` jar.
- `tests/screens/run.sh`: the build's `ScreensTest` without the Android build tools. It needs a JDK 21, the SDK's `android.jar` and Robolectric (the script says how to fetch it).
