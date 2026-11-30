# Curfew

Blocks apps on your Android phone at the hours you choose. Free, no account, no internet permission: nothing leaves the phone.

## Install

1. On the phone, download [curfew.apk](https://github.com/jpvanacor/curfew/releases/latest/download/curfew.apk) and open it to install (or update).
2. Open Curfew and tap **Open Accessibility settings**. Turn on **Curfew** (under Downloaded apps or Installed apps).
3. If the switch is greyed out or says "Restricted setting": open **App info** for Curfew, tap **⋮** at the top right, choose **Allow restricted settings**, then turn Curfew on again.

Curfew shows "Blocking is on" when it works.

## Use

- **Add schedule**: name, the days it starts, start and end time, and what to block.
  - *Only the apps I choose*: blocks the apps you pick.
  - *The whole phone, except the apps I choose*: blocks every app except the ones you allow.
- An end time before the start time ends the next day (22:00 to 07:00). The same start and end time lasts 24 hours.
- Calls, the home screen, the keyboard, alarms and Curfew itself are never blocked.
- When you open a blocked app, Curfew goes to the home screen and shows until when it is blocked.

## Strict mode

With strict mode on, while a schedule runs you can't:

- edit, turn off or delete that schedule;
- turn strict mode off;
- open Curfew's pages in Settings (App info, Accessibility, uninstall): Curfew closes them.

Changing the phone's date or time does not end a block early. You can still add new schedules and edit the ones that are not running. Updates to Curfew install only when no strict block is running (the install screen shows Curfew's name, so it is closed too).

## Limits

- Notifications from blocked apps still arrive.
- A video already in picture-in-picture may stay on screen.
- Restarting the phone in safe mode turns off all downloaded apps, Curfew included. That is the way out in an emergency.

## Build

Every push to `main` runs the unit tests, builds the signed APK and publishes it as a release (GitHub Actions, `.github/workflows/android.yml`). The signing key is in the repository on purpose, so every build can update the last one: this is a personal sideloaded app.
