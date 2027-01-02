# Changelog

What changed in each version of Attendance Time. Add new changes under **Unreleased** as they are made. When a version is released, its section becomes the notes on the GitHub Releases page.

Write them like TailPrint Time's release notes: a bold line saying what the release is about, then bold groups by app (**All apps**, **Android apps**, **Phone**, **PC and tablet**, **Server and apps**, **Windows app**), with short plain bullets that start with a bold feature name or "Fixed:", and a note on what to update together. Keep each bullet on one line, as the app's Update page shows line breaks.

## Unreleased

**A privacy policy**

**Phone**
- **Privacy policy:** the Google Play version links to it at the bottom of the home page. It says what is kept about the people counted, where it is and how to delete it.
- **Google Play version:** **Support** has a **Tip the dev** button for Ko-fi and no PayPal button.
- **Rotation and large screens:** the phone app now rotates and fits tablets and foldables, with full edge-to-edge inset handling.

**Android apps**
- **Smaller, optimised builds:** code shrinking and optimisation are now on for release and Google Play builds, with an updated AndroidX Fragment dependency (`1.8.9`).

**PC and tablet**
- **Google Play versions** of the tablet apps: the same **Tip the dev** button, a link to the privacy policy, and Google Play does the updating. The Windows app and the files from GitHub are unchanged.

## 1.14.8 - 2026-12-29

**Nothing counts after time is up**

**Phone**
- **Fixed:** at the end time, or when the session is ended on the server, the phone leaves the camera, goes back to the home page and **Start counting** turns grey.
- **Changed:** counting now always stops at the end time, so the **Stop at end time** switch is gone.

**Server and apps**
- **Fixed:** counts made after the session ended are thrown away, also from a phone that was away at the time.
- **Orange dot:** people counted after **Open again** have an orange dot, on screen and in the Excel file.

**PC and tablet**
- **Fixed:** "Not seen" stays on one line.

**Windows app**
- **Changed:** **Save as Excel** now saves to the Desktop.

Update the server and the phones together.

## 1.14.7 - 2026-12-29

**Export chosen days**

**PC and tablet**
- **Chosen days:** Save as Excel can now include only the dates you pick, such as every Sunday of the month plus a holiday.

## 1.14.6 - 2026-12-29

**Check for updates by hand**

**PC and tablet**
- **Check for updates:** a new button beside the version under Settings on the server asks GitHub right away.

## 1.14.5 - 2026-12-29

**New Android package name**

**Android apps**
- **Changed:** the apps are now `com.crescendotime.attendancetime`. Android sees them as new apps, so they do not install over 1.14.4 or older.
- **To move:** let the old app send its waiting counts, install the new one, pair it again, then uninstall the old one. The Update button in an old app cannot do this.
- **Tablet as server:** first back up the old app (Maintenance) and note the recovery code, then restore it in the new one.

## 1.14.4 - 2026-12-28

**Offline and Online show within seconds**

**All apps**
- **Fixed:** an open app now notices within seconds when the server is back, and much sooner when the server drops off the network.
- **Keep-alive:** the server sends a small alive signal every 10 seconds, only to apps that are open.

Update the server and the apps together to get the quicker notice.

## 1.14.3 - 2026-12-28

**Update inside the app, and changes that show at once**

Update the server and the phones together. The time zone fix needs both of them updated.

**Android apps**

- **Update inside the app:** the new-version banner's button now opens a page with what changed and a **Download** button that fills as it downloads, then Android's own install box. The list of changes fades out above the button.
- **New app icon** (the clock and cup) on the phone, and the same clock in the small title bar (also on a tablet held upright).
- **Time zones:** the phone now follows the server's days and times, so a phone set to another zone no longer counts in the wrong time or loses counts near midnight.
- Changing the phone's clock while away from the server no longer changes the times it sends.
- Fixed: **Moments** on the phone only caught up after closing and reopening the app. It now updates by itself.

**Server and apps**

- **Changes show at once:** the server now sends changes to phones, helpers and its own screen as they happen, so they no longer keep asking for them (every 20 seconds on phones, every 1.5 seconds on PC and tablet screens). This should be easier on the phone's battery.
- The first sighting is kept in more cases: also when it is a face settled later on the **Review** page.
- Fixed: looking for an update while a new release was still getting its files could hide the update for up to an hour. The next look now asks again.

**Windows app**

- The new-version banner still takes you to the Releases page.

This release includes everything from 1.14.0 to 1.14.2.

## 1.13.2 - 2026-12-26

**Gender guesses are back, and smoother pages**

**PC and tablet**

- Fixed: **Add from a photo** left every new person's gender at **Not set**. The box for naming a face now fills in a guess from the photo, which you can change. People you already added keep what they have.

**Phone**

- **Room panel:** the room is chosen from the panel at the bottom of the screen again, as in 1.12.1. It now reaches the bottom edge, stays clear of the navigation bar, and slides up and down as it opens and closes.
- **Page slides:** opening a page slides it in from the right, and going back slides it out again.

## 1.13.1 - 2026-12-26

**Please update: fixes for popups, long names and tablets**

1.13.1 replaces all earlier downloads, which have been taken down. Install it over your current app.

**All apps**

- **Drawn room icons** in place of emoji. Typing any emoji still works, and rooms you already have switch to the matching drawing by themselves.
- **Photos in lists:** lists of people show each person's photo. Initials stay for anyone without one.
- **Name an Unknown:** typing a name now lists the registered people who match, with their photos, the most alike face first. Pick one, confirm, and the two are joined.
- Long names of rooms, people, phones and computers stay on one line and end in "…". The full name stays where you edit it and in the Excel file.
- Going back from another page finds the page where you left it, for example the People page after adding from a photo.
- **New version warning** on **Today** (PC and tablets) and above **Session** (phone), with a button to the Releases page. Each app asks GitHub when it opens and then once a day. Nothing about your list is sent.
- Removed the support for Samsung DeX and split screen that 1.10.0 added to the phone and tablet apps. They size and turn as they did before. The Windows window keeps its fixes.

**Phone**

- The sign on the home page fades softly into the page below it, without a dark band.
- The room is chosen from a list that opens under **Session**, in place of the panel from the bottom of the screen.
- The bottom of the home page reads "Made by Crescendo_BLYAT".

**PC and tablet**

- **Add from a photo** takes several photos at once. Go through them with **Previous** and **Next**.
- The version number is at the bottom left, under the computer's name.
- A helper shows the server's name beside the green dot, without "Connected to". If the server cannot be reached, the dot turns into a ring and "Not connected" shows.
- Tablets held sideways: the sign above the menu is large again, as on the PC.
- Fixed: pressing **Enter** in a popup (for example **Add room**) closed it without saving (also on helpers).
- Fixed: saving a person's name, birthday or gender failed with "the request could not be read" (since 1.7.0).
- Fixed: on the PC, the ring around a selected button was cut off at the top.
- Fixed: a very long name ran under the checkbox in **People**, and pushed the "?" of **Remove** onto its own line.
- Fixed: on tablets, **Add from a photo** showed a broken picture in place of the chosen photo.
- Fixed: on tablets held upright, the person's details beside the **People** list were squeezed, and **Move to New** stuck out of its card.
- Fixed: under **Just counted** on **Today**, the time dropped onto a line of its own.

This release includes everything from 1.10.0 to 1.13.0.

## 1.10.0 - 2026-12-26

- **Update the server and all phones together**, because older phone apps still set their own date, time and room.
- New **Rooms** page on the server: add, rename and delete rooms, each with an emoji, and set the date and time phones count in.
- Phones only choose a room. They can no longer set the date or time, or type a room name.
- The Excel file is saved on the server only. Phones and helper PCs and tablets no longer export it.
- The Excel file has the pages **Global** (was Regular), **New** and one per room. A room's page lists who was first seen there each day.
- Fixed: making the Windows window small no longer squeezes text or cuts off buttons. Un-maximising gives a roomy window that fits your screen's scaling, it cannot be dragged smaller than its pages can show, and the pages rearrange to fit.
- The tablet apps fit small, narrow and freely resized windows, such as on Samsung DeX and in split screen.
- The phone app works on Samsung DeX and in split screen: its window can be any shape, pages stay a tidy column in wide windows, the camera has its panel beside it, and resizing does not stop a count. A phone with the app full screen stays upright as before.
- The whole neon sign shows on the phone, Windows and tablet: TIME is no longer washed out or cut off.
- Windows and tablet: the round brick wall behind the sign is complete, in a tile with rounded corners.

## 1.9.3 - 2026-12-26

- Windows now shows **Crescendo_BLYAT** as the publisher, for both the server and the client, and the app's size under **Installed apps**.
- The setup file and the program name the GPL-3.0-or-later license.

## 1.9.2 - 2026-12-26

- The Windows setup file is now called `AttendanceTime-Setup-X.Y.Z.exe`, because it installs either the server or the client. It still asks which one, and it updates an installed copy as before.

## 1.9.1 - 2026-12-26

- The **Reddit** button now opens the support subreddit, [r/CrescendoTime](https://www.reddit.com/r/CrescendoTime/).

## 1.9.0 - 2026-12-25

- New: a **Support** card with Ko-fi, PayPal and Reddit, at the bottom of the phone's home page and under **Settings** on the PC and tablet server. A helper finds it under **Moments**.
- The code is now under the **GNU GPL, version 3 or later**, instead of Apache 2.0. Versions up to 1.8.0 stay available under Apache 2.0.

## 1.8.0 - 2026-12-25

- The tablet now has two apps: **Attendance Server** keeps the list, and the new **Attendance Client** (`AttendanceTabletClient-1.8.0.apk`) connects to a server. Neither asks which one to be. The server app is now the file `AttendanceTabletServer-1.8.0.apk` and updates the old one in place.
- A tablet that was helping through Attendance Server needs Attendance Client and a new code.
- Windows: **setup now asks Server or Client**, instead of the program asking when it first opens. A client is called **Attendance Client** in the Start menu. An update keeps what the PC already is, with its data.
- Windows: setup can add a **desktop shortcut**, for a server or a client.

## 1.7.0 - 2026-12-25

Update the server first, then the phones and helpers. Phones stay paired.

- New: **everyone has an ID** such as AT-00001, so people with the same name and birthday can be told apart. People you already have are numbered in the order they were added. A merge keeps the ID of the entry that stays, and the other one still finds them.
- Fix: the start and end time wheels now scroll, and offer every minute.
- New: Unknown names show which phone added them, such as **Unknown-K7-01**. Every phone has its own short code, listed under **Devices**, and its own count. Names already given stay as they are. Update every phone too: an older app takes the new names for registered people.
- Fix: strangers counted while the server is away are named and numbered at once, not all called Unknown. Counts already waiting on a phone are numbered too.
- Search by name or ID wherever you pick a person. The phone's **People** page now has a search box.
- The Excel sheet and the month shown on screen have an **ID** column before **Name**.
- Changing other details of one of two people with the same name no longer asks whether to join them.

## 1.6.0 - 2026-12-25

Update the server first, then the helpers. Phones stay paired and work as before.

- New: **several people can manage the entries at once.** Other Windows PCs and Android tablets connect to the server with a one-time code, under **Devices**, **Add a helper**. They can edit, merge, remove, review and correct attendance. Backups, settings and pairing stay on the server.
- While one person edits someone, everyone else sees who it is, and edit, merge and remove are greyed out. The server refuses a second change, from the phone app too.
- A device with nothing on it asks on first start whether to connect to a server or be one.
- The **Phones** page of the server is now called **Devices**.

## 1.5.1 - 2026-12-25

The phone's Server card now shows only **Connected** or **Not connected**, so it fits on one line. The number of paired phones is gone from the phone app. Phones stay paired.

## 1.5.0 - 2026-12-25

Update the server first, then the phones. Phones stay paired. This also brings everything listed under 1.3.0, which was published without its files. There is no version 1.4.0.

### Tablet server

- New: **Attendance Server for Android tablets**. A tablet can now be the server in place of the PC, with the same pages laid out for a large touch screen, light and dark, flat or upright.
- It goes on with the screen off and starts again with the tablet.
- The month's sheet can be read on the screen, saved as Excel and shared.
- **Add from a photo** works on the tablet too, with a photo from its gallery or files.
- A backup from the PC brings everyone and their attendance over.
- The app can be locked with the tablet's fingerprint or PIN.

### Phone app

- People who walk past too quickly to be recognised are no longer missed silently. Their photo waits in **Review** on the PC, so you can say who it was.
- Someone registered who walks fast is counted more often. Two matching looks count even when they moved far between the pictures.

### Windows server

- New: **a setup file**, `AttendanceServer-Setup-1.5.0.exe`. It installs the server with a Start menu entry and an uninstaller, and later versions update it in place. Data and paired phones are kept, and uninstalling asks before deleting anything.
- New layout, the same as the tablet's: it fills a wide window with two columns, has clear space around the edges and shows no scroll bars. Scrolling works as before.
- New: the month's sheet can be read on screen under **Sheets**.
- **People** shows the chosen person's photo and details beside the list.
- Settings are saved as soon as you change them.
- New: **Add from a photo** under People. Upload one photo of the room and say who each face is, or pick someone already registered. The phones know them from then on. The photo stays on the PC and is not kept.
- The program file is larger, about 60 MB, because it now finds faces itself.

## 1.3.0 - 2026-12-25

Update the PC first, then the phones. Phones stay paired.

### Phone app

- New: join an Unknown with someone already registered by picking them from the photos. Open the Unknown and tap **Already registered?** The most alike come first. If you are not sure, they stay Unknown.
- **Add a person** takes one photo from the front. Nobody has to turn their head. With one photo the app misses a few more people than with three, and they show up as Unknown or under Review.
- Going back on the home page closes the app only the second time, and so does leaving a count. One swipe by accident does nothing.
- The menu with three dots is gone. Everything in it is on the home page.

### Windows server

- New: **Merge** beside every Unknown under People, with the same photo picker. It is also in **Review**, under **Who is it?**

## 1.2.0 - 2026-12-25

Update the PC first, then the phones. Phones stay paired.

### Phone app

- New: a notification when counts made without the PC have been sent, also while the app is closed. Android asks once whether the app may show it, the first time counts are left waiting.

### Windows server

- No changes. It gets the same version number as the phone app.

## 1.1.1 - 2026-12-25

New logo: a neon clock with a cup of coffee inside, on the phone, the PC and in every icon. Nothing else changes. Update the PC first, then the phones. Phones stay paired.

### Phone app

- New logo at the top of the home page and in the small title.
- The app icon shows the whole neon sign, with nothing cut off at the edges.

### Windows server

- New logo in the window.
- New icon in a flat sticker style, a blue clock with a red cup, for the program file, the window, the taskbar and the tray.

## 1.1.0 - 2026-12-25

Update the PC first, then the phones. Phones stay paired.

### Phone app

- New: **Roll call** checks that everyone counted today is still with you, for a fire drill, a bus or the end of a trip. All phones share one list of who is missing. It also works away from the PC.
- New: **Moments**. While counting, the phone points out birthdays, people who are back after a while and long runs, and shows who is usually here but has not been seen yet.
- New: the edges of the camera picture glow green when everyone in view has been counted.

### Windows server

- New: **Roll call** page to start, follow and end a roll call, with the results of earlier ones.
- New: **Moments** page with people who have been missing lately, birthdays of the week and the longest runs. One switch turns it off on the PC and the phones.
- New icon for the taskbar, the window and the program file, drawn from the neon logo to stay clear at small sizes.

## 1.0.2 - 2026-12-25

Update the PC first, then the phones. Phones stay paired. They load the list of people once more after the update.

### Phone app

- New look: gradient buttons, icon tiles and a logo that shrinks into the title as you scroll. Start counting is right under the logo, date, time and room are in one Session card, and a menu holds Add a person, Export to Excel and Server.
- New: counting can start without the PC. The phone saves everything, corrections by hand included, and sends it when the PC is reachable, also while the app is closed. The PC joins it with what other phones counted, so nobody is counted twice.
- New: the counting page says when a face is not recognised and you should move closer. Faces that stay unclear go to the review list on the PC.
- Fixed: someone listed twice, once by name and once as Unknown, could be skipped. They now count under their name.
- Changed: debug logging is off. A switch under Server turns it on when a problem needs a closer look.

### Windows server

- New look to match the phone app, with dark mode that follows Windows.
- New tray icon that stays clear at small sizes, on light and dark taskbars.
- Changed: the window opens maximised.
- New: **Review** under People keeps the faces a phone was not sure about. They are not counted until you say who it is, and stay until you decide.
- New: backups are encrypted, older ones too. Write down the recovery code in Maintenance: another PC needs it to open them.
- New: a second backup folder, such as a USB drive.
- Fixed: after the PC restarted, a phone could miss people who were added, renamed or removed.
- Fixed: counts could be lost when the PC could not save them, for example with a full disk. Phones now keep them and try again.
- Improved: **Start with Windows** switches to the new version once you have opened it.
- Changed: debug logging is off. A switch in Settings turns it on.

## 1.0.1 - 2026-12-25

### Phone app

- Fixed: in near darkness, people the app already knew could be added again as Unknown.
- Improved: registered people are recognised from further away.

### Windows server

- No changes. The PC and phones already paired keep working as they are.

## 1.0.0 - 2026-12-24

First version.

- Count who is in the room with the phone's back camera and face recognition.
- Several phones can count at once. They sync through a Windows PC on the same network, so nobody is counted twice.
- Faces nobody has registered are added as Unknown-1, Unknown-2 and so on, with a photo, ready to be named.
- One Excel file per month, with Regular people on page 1 and New people on page 2.
- Move people to Regular, make backups and clean up the database on the PC.
