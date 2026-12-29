<p align="center">
  <img src="docs/logo.png" alt="Attendance Time logo" width="512" height="512">
</p>

# Attendance Time

Counts who is in the room with a phone's back camera and face recognition. Several phones can count at once in the same building. A server on the same network, a Windows PC or an Android tablet, keeps the shared list, so nobody is counted twice. Other PCs and tablets can connect to it, so several people can manage the entries at the same time.

| Part | What it is |
| --- | --- |
| `android/` | The phone app (Kotlin, Jetpack Compose, Android 10 and up, light and dark) |
| `server/` | Attendance Server for Windows 10 and 11 (Go, SQLite, light and dark) |
| `android/tablet/` | Two apps for Android tablets (Android 10 and up, light and dark): **Attendance Server** and **Attendance Client**. Each is the program from `server/` inside an app |
| Apple version | An iPhone app is planned. It is not available yet |

## What it looks like

![The phone app in light and dark: home, settings and records, people, and the result of a count](docs/phone.png)

![The Windows app in light and dark, on the Today page](docs/windows.png)

Both apps follow the light or dark setting of the device. The people shown are made up.

## Set up

1. **PC:** run `AttendanceTime-Setup-1.14.7.exe`, choose **Server**, then open **Attendance Server** from the Start menu. When Windows asks about the network, allow **private networks**. See [Installing on Windows](#installing-on-windows).
2. **Phone:** install the APK and open Attendance Time.
3. **Pair:** on the PC choose **Devices**, then **Pair a phone**. Scan the code with the phone, or type it in. Both must be on the same Wi-Fi.
4. **Rooms:** on the PC choose **Rooms** to add your rooms and set the time. See [Rooms, date and time](#rooms-date-and-time).
5. **Count:** tap **Start counting**. If the phone is in another room, tap the **Session** card first and choose it.

The count stops at the end time and the phone goes back to the home page by itself. Further down the home page you can turn on a beep for each new person. **Add a person** and **Server** are there too.

Nobody has to pose. People are added while you count, once they face the camera for a moment. **Add a person** takes one photo from the front. To name a whole group at once, see [Add everyone from one photo](#add-everyone-from-one-photo).

Going back on the home page asks for a second time before the app closes. The same goes for leaving a count.

The files are not signed by a known publisher. Windows may show a SmartScreen notice (choose **More info**, then **Run anyway**), and Android asks you to allow installs from the app you opened the APK with.

The window opens maximised. Un-maximised or snapped to a side it stays usable: its pages rearrange to fit.

Closing the PC window leaves the server running in the tray. Use **Quit** in the tray menu to stop it.

## Installing on Windows

Setup asks what the PC is for. Nothing is chosen ahead. On its last page, **Add a desktop shortcut** is ticked; untick it if you want none.

- **Server:** this PC keeps the list, and phones connect to it. Choose this for your first or only PC.
- **Client:** this PC helps with a list kept on another PC or tablet. It appears as **Attendance Client** in the Start menu.

An update does not ask again once a PC keeps a list or is connected to a server. Until then, run the setup again to change the choice.

The setup file puts Attendance Server in `%LOCALAPPDATA%\Programs\Attendance Server` for your Windows account, with a Start menu entry and an entry under **Settings**, **Apps** in Windows. It does not need an administrator.

- **Updating:** run the newer setup file. It closes the running server, replaces it and keeps everyone, their attendance and the paired phones.
- **Moving from the single file:** if you have been opening `AttendanceServer-x.y.z.exe` from a folder, just run the setup. The installed copy uses the same data, and **Start with Windows** moves to it. Windows may ask about the network once more. Afterwards you can delete the old file.
- **Uninstalling:** removes the program. It asks whether to delete the attendance data too, and keeps it unless you choose **Yes**. A second backup folder is never touched.

## A tablet as the server

A tablet can take the place of the PC. It keeps the list, pairs with the phones and has the same pages as the PC window, with larger things to tap. Held upright it has its menu along the bottom.

1. **Install** `AttendanceTabletServer-1.14.7.apk` on the tablet and open **Attendance Server**.
2. Allow notifications, and choose **Allow** where the app asks to run without battery limits. Without that, Android may stop the server while the screen is off.
3. **Pair** each phone under **Devices**, **Pair a phone**. Phone and tablet must be on the same Wi-Fi. The phone app calls every server "the PC".

Good to know:

- Keep the tablet plugged in. The server goes on with the screen off or another app open, and a small notification shows that it runs. **Settings**, **Stop** ends it.
- After a restart the server starts by itself once the tablet has been unlocked. Some makers, Samsung among them, also have their own list of apps that are put to sleep. Leave Attendance Server off that list.
- If the tablet has a PIN or fingerprint, the app asks for it before it shows names and photos. The server runs while the app is locked.
- Under **Sheets**, **Save as Excel** puts the file in Downloads and offers to share it. The second backup folder can be a USB drive or memory card.

**Moving from the PC:** on the PC choose **Maintenance**, **Back up now**, then **Open folder**, and copy the newest `.attbak` file to the tablet. Note the **Recovery code**. On the tablet choose **Maintenance**, **Choose backup**, and type the code. Then unpair each phone under **Server** and pair it with the tablet. Counts not sent yet are lost when a phone is unpaired, so let phones send them to the PC first.

Use one server at a time. A PC and a tablet do not share their lists with each other.

## How changes reach everyone

The server pushes changes. A phone, helper or server screen opens one line to the server and listens; it does not keep asking. The server writes on that line when something changes, and a tiny empty line every 10 seconds so a dead connection is noticed. A stopped server shows at once, one that dropped off the network within about 30 seconds, and a server that is back within about 10 seconds. After being away, a phone reconnects and receives only what it missed. Counts and edits are sent to the server as they happen, or as soon as it can be reached.

The phone listens only while the app is on screen. A closed app catches up when you open it. Update the server and the phones together.

## Several people at once

One PC or tablet is the server and keeps the list. Other PCs and tablets on the same network can help manage it. A PC uses the same setup file as the server, where you choose **Client**. A tablet has its own app for this, **Attendance Client**.

1. **On the server:** open **Devices**, and under **Add a helper** choose **Show the code**.
2. **On the other PC:** run the setup file and choose **Client**.
   **On another tablet:** install `AttendanceTabletClient-1.14.7.apk` and open **Attendance Client**. It only connects; it cannot be a server.
3. Type your name and the code. If the server is not found, type its address too.

A helper has the same **Today**, **People**, **Roll call**, **Moments** and **Sheets** pages: names and details, merging, removing, review, correcting attendance, adding from a photo and viewing the month's sheets. Changes show on every screen at once. **Rooms**, saving the Excel file, **Maintenance**, **Settings**, pairing and adding or removing helpers stay on the server.

**One editor per person.** While someone is changing a person, everyone else sees who it is, and edit, merge and remove are greyed out for them. The server refuses a second change too, from a helper or a phone, and it stops a save that would overwrite a newer one. A person is free again after saving or closing, after two minutes without touching anything, or half a minute after that device drops off. The server can always **Take over**.

A PC that keeps people, sessions or paired phones stays a server, also after an update. The tablet client runs only while you use it: it has no notification and does not start with the tablet. To stop helping, choose **Disconnect**. To stop someone else helping, choose **Remove** under **Devices** on the server.

## Rooms, date and time

The server decides where and when a count happens. Phones only choose which room they are in.

On the PC or tablet, open **Rooms**:

- **Add room** gives it a name and an icon, which the phones show. Pick one of the drawn icons, or type any emoji: one without a drawing shows as the emoji itself. A new server starts with **Main room**, and there is always at least one room.
- **Time** is the same for every room, every day, until you change it.
- **Date** is today, unless you set one later day for a special event. After that day it is today again.
- A new name for a room also shows on past sheets. Deleting a room keeps its attendance.
- Room names used before there was a list are under **Used before, not on the list**.

A phone that cannot reach the server goes on with the rooms and time it last got. If the room was deleted or the time changed meanwhile, its count keeps what it was made with. Update the phones together with the server: an older phone app still picks its own date, time and room.

## How counting works

- Phones that start in the same time frame join the same session. Someone already counted by one phone is skipped by the rest.
- A name needs two matching looks. A face the app is unsure about is never guessed.
- A face nobody has registered is added with a photo from the counting, under a name such as `Unknown-K7-01`. `K7` is the code of the phone that added them, shown beside each phone under **Devices** on the server, and every phone counts its own: `01`, `02` and so on. So phones counting without the server never pick the same name. A phone learns its code the first time it reaches the server; until then it shows `Unknown-1`, and the server puts the code in when that arrives. Faces added from the server's review page use the code of the phone that saw them, or `PC` if it is no longer paired. The person has to face the camera. Lists of people show everyone's photo. Use the pencil button to fill in the name, birthday and gender. The picture button opens the photo.
- When an Unknown is someone already registered, join them by hand: open the Unknown on the phone and tap **Already registered?**, or choose **Merge** under **People** on the PC. Pick the person from the photos, the most alike come first. Or type part of their name or their ID in the **Name** field: matching people are listed under it with their photos, and you pick one there. Their attendance is joined and the app learns that look, so it knows them better next time. If you are not sure, leave it: they stay Unknown until you decide. Joining needs the PC and cannot be undone.
- If you type a name that already exists, the app asks whether it is the same person and can join the two.
- Only what a camera sees inside the time frame counts. At the end time, or when you choose **End session** on the PC, phones leave the camera and go back to the home page, and **Start counting** is grey. The PC judges every count by the time on it, so a phone that was away when the session ended cannot add people afterwards.
- **Open again** on the PC lets phones count in that day's session once more, until you choose **End session**. People counted then, by the camera or by hand, get an orange dot.
- A count can start and go on without the PC. The phone saves it and sends it once the PC is reachable, also while the app is closed (Android decides when, about every 15 minutes). A notification tells you when everything has arrived. The PC joins it to the session in the same time frame, whatever the room, and drops duplicates. Pairing, adding a person by hand and changing names still need the PC.
- When several phones saw the same person, the first sighting is the one kept, with its time, phone and room, whatever order the phones send in. Days and times follow the server's time zone, not the phone's, and a phone keeps the server's time while away, even if someone changes its clock. The exception: a phone that is restarted and has its clock changed while still away from the server.
- A face the phone cannot settle on, or that was gone too quickly, is not counted. It waits under **People**, **Review** on the PC, with a photo, until someone says who it is or removes it.
- Nothing is removed by itself: Unknown people and faces to review stay until you remove them.
- Gender is a guess from the photo to save typing. Check it.

### A phone on a stand by the door

People can walk past without stopping or looking at the phone.

- Point it at people as they walk towards it, a little beside their path and at face height. From the side it misses many.
- It works best for people who are already registered. Someone new has to be close and facing the camera for about a second, so add people first.
- Someone who passes too fast to be recognised is not counted, but their photo waits under **People**, **Review** on the PC when the camera saw their face clearly once. Look there after a busy count.
- Someone the camera never saw clearly, such as behind another person, is still missed. Check the list when it matters.

This was measured in a simulation with public photos, not yet with a phone at a real door.

## Add everyone from one photo

On the PC or tablet, open **People** and choose **Add from a photo**. Pick a photo of the room with everyone facing the camera, or several at once. Every face it finds gets a frame.

- With several photos, go through them with **Previous** and **Next**. Someone you have named is suggested when they show up in another photo.

- Choose a face, or **Name them** to go through all of them, and type the name. If they are already registered, pick them from the photos instead, and the app learns that look too.
- The gender of someone new is filled in as a guess from the photo, as on the phone. Check it, or choose **Not set**. Someone already registered keeps their own details.
- A face that looks like someone registered shows their name with a question mark. Nothing is saved until you confirm it.
- Named it wrong? Choose the face again to take the name off.
- Faces you leave out are not saved. If a phone sees them later, they are added as Unknown as usual.
- A dashed frame means the face is too small to recognise. Take a closer photo, or several of smaller groups.
- This registers people. It does not count them as present.
- The faces are found on the PC itself. The photos are not kept, only a small picture and the face data of the people you name.

JPG and PNG work. HEIC photos have to be saved as JPG first.

## Roll call

A roll call checks that everyone counted today is still with you: after a fire drill, before the bus leaves, at the end of a trip.

![Starting a roll call, who is still missing, everyone found, and the Moments page](docs/together.png)

- Start it on any phone under **Everyone together**, or on the PC under **Roll call**. It shows on every connected phone, and what one phone finds counts for all.
- Point the cameras at the group. The names of people still missing stay on the screen until they are found. **Here** marks someone by hand.
- It works away from the PC. Each phone already knows who was counted today, goes on by itself, and joins its list with the others once the PC is reachable. Until then phones do not see each other's results.
- It looks for people the app knows and adds nobody new. Attendance and the Excel file are not changed.
- It is a help, not a safety system. The camera can miss people, so count heads as well when it matters.

## Moments

While counting, the phone says when it is someone's birthday, when someone is back after being away, and when someone has come 10, 25, 50 or 100 times in a row. It also shows who is usually here at that time and has not been seen yet. The edges of the picture glow green when everyone in view has been counted.

**Moments** on the phone and the PC lists who has been missing lately and the birthdays of the week.

- "Usually" means most of the last eight times on the weekdays that person comes, at the same time of day. It takes about two weeks of counting to learn, longer for a weekly group.
- "Missing lately" means at least three of their usual days in a row.
- Birthdays come from the details saved for each person.
- The phone's list updates by itself while the app is open.
- It is all worked out on the PC from the attendance already there. Turn it off with **Notice moments** on the PC, for the phones too.

## Everyone has an ID

Each person gets a number such as `AT-00001`, so two people with the same name and birthday can still be told apart.

- The server gives it out and it never changes, also after a rename. It is never used again, not after someone is removed, after **Start over** or after restoring an older backup. After `AT-99999` it only gets longer.
- People added before 1.7.0 are numbered in the order they were added.
- When two entries are merged, the one that stays keeps its ID, and searching the other one still finds them.
- **People** shows every ID, on the phone, Windows and tablet. Other lists show it only where two people share a name.
- Search by name or ID: `47`, `AT-47` and `AT-00047` all find the same person.
- A stranger added while the phone is away from the server shows **ID after sync** until it arrives.
- Backups and moving to a tablet server keep the IDs.

## Regular and New

The first count is the **initial scan**. Everyone added during it goes to **Regular**. It ends by itself after the first session, or from **Maintenance** on the PC. People added later go to **New** until you move them to Regular in **People** on the PC.

**Start over** in Maintenance opens the initial scan again. You can keep everyone or erase everything. A backup is made first.

## The Excel file

One file per month, saved on the server only, under **Sheets**. The same pages show there on screen.

**Save as Excel** asks which days to include:

- **All days** gives a column for every date of the month.
- **Chosen days** gives a column only for the dates you pick. Tap a weekday, such as **Sun**, to take every one of them in the month, and tap single dates on the calendar to add or remove them. A dot marks dates with attendance. Everyone stays on **Global** and **New**, and a room's page lists the people seen there on the chosen dates. The file name ends in "chosen days".

- **Global** has the Regular people, and **New** the New ones.
- Then comes one page per room, with the people from both who were first seen there.
- Each day is decided by itself. Someone first seen in the Balcony on Monday and in the Main room on Tuesday is on both pages, with that day marked on each.
- Someone marked present by hand is on **Global** or **New** only, until a camera sees them.

Each page has an ID column, a Name column, one column per date, `●` for present (orange when counted after the session was opened again), and the number of people present at the bottom of each date.

## Looking after the database

In **Maintenance** on the PC:

- **Compact** checks the database and frees unused space.
- **Cleanup** shows what it would delete before you confirm: old attendance (with the roll calls of that time), empty sessions, leftovers of removed people, unused phones and old activity.
- **Backups** are made every day and the last 14 are kept. Backups you make by hand stay until you delete them.
- **Second folder** copies every backup to a USB drive or a shared folder. If the drive is not there, copying catches up when it is back.
- **Recovery code** opens your backups on another PC. Write it down and keep it apart from the PC and the drive. Without it, a backup cannot be opened when this PC is gone. To move to a new PC, set the same second folder there and choose **Restore**.

Data is kept in `%LOCALAPPDATA%\Attendance Server`. On a tablet it is in the app's own storage and goes when the app is uninstalled, so set a second folder.

## New versions

On tablets and Windows, the bottom of the side menu, on the left, shows the version of the app on that device.

When a newer release is out, a pale red warning with a **Get the update** button shows. On the PC and tablets it is at the top of **Today**, and on the phone above **Session**. It only shows when there is a newer version, and only once that version's file for the device is on the release.

To look right away on the server, open **Settings** and tap **Check for updates** beside the version. On the PC it says whether you have the latest version, and a newer one brings up the warning at the top of Settings. On a tablet server it opens the **Update** page.

- **Phone and tablet:** the button opens an **Update** page in the app, with what changed in every version you do not have yet and a **Download** button. The button shows the progress as it downloads, then Android asks whether to update. If you close that box, the button says **Install** and the file is not downloaded again.
- **The first time**, Android also needs to be told that the app may install updates: tap **Settings**, turn on **Allow from this source**, and come back.
- **Windows:** the button opens the [Releases page](https://github.com/Crescendo-BLYAT/attendance-time/releases/latest). So does a tablet client that is older than the server it helps.

Android only installs an update signed with the same key as the app you have. Apps up to 1.13.2 have no Update page, so update to the next version the old way. Since 1.14.5 the apps have the package name `com.crescendotime.attendancetime`, so an older app cannot update to it: install the new app, pair it again and uninstall the old one.

Each app asks GitHub for the latest release when it opens, then once a day, and when you tap **Check for updates**. Nothing about you, your device or your list is sent, though GitHub sees the internet address the question comes from, as with any web page. Opening the Update page also reads the changelog from GitHub, and **Download** fetches the new file from there. Without internet nothing happens.

## Privacy and security

- Photos and face data stay on your server, the PC or tablet, and the paired phones. Nothing about them goes to the internet. The only thing that does is the check for [new versions](#new-versions), and the download when you ask for one.
- Helpers see names and face photos on their screen. Their device keeps only its pairing key, and the connection is encrypted and tied to the server it paired with. Removing a helper on the server ends their access.
- Traffic between phone and PC is encrypted, and a phone only accepts the PC it was paired with. Pairing codes work once and expire after 5 minutes.
- Phones store their copy encrypted. Unpairing a phone clears it the next time it connects.
- Backups are encrypted. The recovery code is kept in the data folder of the PC, so this protects copies that leave the PC, such as on a USB drive.
- On a tablet, other apps cannot read the data. Set a screen lock, which Android also uses to encrypt the storage.
- The database on the PC is **not** encrypted. Use a password on the Windows account, and BitLocker if you can.
- Debug logging is off unless you switch it on, in **Settings** on the PC or under **Server** on the phone. Turning it off deletes the log.
- Removing a person deletes their photo and face data right away. Backups made earlier still contain them.
- Face data is sensitive personal data in many countries. Tell people you use it and check the rules where you are.

## Build

Android (JDK 17 or newer and the Android SDK):

```sh
cd android
./gradlew :app:assembleDebug
```

For a signed release, add `android/signing.properties` with `storeFile`, `storePassword`, `keyAlias` and `keyPassword`, then run `:app:assembleRelease`.

Tablet server (also needs Go and the Android NDK; `ANDROID_NDK_HOME`, or one installed in the SDK):

```sh
cd android
./gradlew :tablet:assembleDebug
```

It has the version number and signing key of the phone app. Add `-Pabis=x86_64` to run it in an emulator.

On Windows use `gradlew.bat` in place of `./gradlew`.

Windows server (Go 1.24 or newer, from any system):

```sh
cd server
GOOS=windows GOARCH=amd64 CGO_ENABLED=0 go build -trimpath -ldflags "-s -w -H windowsgui" -o AttendanceServer.exe .
```

The same in PowerShell on Windows:

```powershell
cd server
$env:CGO_ENABLED = "0"
go build -trimpath -ldflags "-s -w -H windowsgui" -o AttendanceServer.exe .
```

The installer needs [NSIS 3](https://nsis.sourceforge.io) as well. It packs the program built under the version in its name:

```powershell
cd server
winget install NSIS.NSIS   # once
$v = "1.5.1"
$env:CGO_ENABLED = "0"
go build -trimpath -ldflags "-s -w -H windowsgui -X main.version=$v" -o "AttendanceServer-$v.exe" .
& "${env:ProgramFiles(x86)}\NSIS\makensis.exe" "-DVERSION=$v" installer\setup.nsi
```

It writes `AttendanceTime-Setup-1.14.7.exe` into `server/`. On Linux, install the `nsis` package and run `makensis -DVERSION=1.7.0 installer/setup.nsi`.

Tests:

```sh
cd server && go test ./...
cd android && ./gradlew :app:testDebugUnitTest
```

`ExtraTest` runs roll calls between two phones and the real server, and needs `ATT_SERVER`. `EndToEndTest` runs two phones against the real server. It is skipped unless `ATT_SERVER` (a server built for your computer) and `ATT_FACES` (a folder of `person_shot.jpg` photos) are set.

## Releasing a version

Releases are built on your own computer and their files are attached by hand. Publishing a release, pushing, tagging or changing the version starts nothing on GitHub.

1. Add the changes to [CHANGELOG.md](CHANGELOG.md) under a `## 1.0.2 - 2026-12-31` style heading, in the style described at the top of that file (these become the release notes).
2. In `android/app/build.gradle.kts`, set `versionName` to the same version and raise `versionCode` by one. Phones refuse an update whose `versionCode` did not go up.
3. Commit and push to `main`.
4. On your Windows computer, double-click **`Release.cmd`** in the repository folder.

`Release.cmd` updates `main`, runs the tests, builds `AttendanceTime-1.0.2.apk`, `AttendanceTabletServer-1.0.2.apk`, `AttendanceTabletClient-1.0.2.apk` and `AttendanceTime-Setup-1.0.2.exe` into `dist/release/1.0.2/`, and shows what will be published. After you type `YES` it creates the release with its tag, notes and the four files.

- **Signing:** it reads `attendance-time-signing-secrets.txt` from inside `X:\My Drive\CrescendoTime\GitHub signing keys\attendance-time.zip`, without unpacking it to disk (only that file). `Release.cmd -PickKey` chooses another, and it is remembered. The APKs must be signed with the app's own key, whose certificate SHA-256 starts `46104e93`, or they would not install over the current apps. Never put this file in the repository.
- **Needs:** GitHub Desktop or Git, JDK 17 or newer, the Android SDK with the NDK, Go, NSIS 3 and the GitHub CLI. It offers to install Go, NSIS and the GitHub CLI if they are missing, and asks you to sign in to GitHub once.
- **Try without publishing:** `Release.cmd -DryRun`.

**Releases are immutable.** Once published, a release's files and tag cannot be changed, and the tag cannot be used again, even if the release is deleted. Attach every file before publishing (`Release.cmd` does), and fix a mistake with a new version. For the same reason the **Release** workflow under **Actions** can no longer add files to a published release.

## Support

Attendance Time is free to use. If it saves you a roll call by hand, you can buy me a coffee: [Ko-fi](https://ko-fi.com/coffeetime_with_crescendo) · [PayPal](https://paypal.me/CrescendoCoffeeTime) · [Reddit r/CrescendoTime](https://www.reddit.com/r/CrescendoTime/). The apps show the same links: at the bottom of the phone's home page, under **Settings** on the server, and under **Moments** on a helper.

The PayPal, Ko-fi and Reddit logos belong to their owners. They only mark links to those services and are not covered by Attendance Time's license.

## Models

| File | Source | License |
| --- | --- | --- |
| `detect.onnx` | [YuNet, OpenCV Zoo](https://github.com/opencv/opencv_zoo/tree/main/models/face_detection_yunet), input size made flexible | MIT |
| `recognize.onnx` | [SFace, OpenCV Zoo](https://github.com/opencv/opencv_zoo/tree/main/models/face_recognition_sface) | Apache 2.0 |
| `ort.mjs`, `ort.wasm.gz` | [ONNX Runtime Web](https://github.com/microsoft/onnxruntime) 1.31.1, runs the models in the server app | MIT |
| `gender.onnx` | [FairFace](https://github.com/joojs/fairface), cut down to gender only and made smaller | CC BY 4.0 |

`server/web/faces` has its own copy of the three models. They must stay the same as the phone's, and a test checks that.

All apps use the [Inter](https://github.com/rsms/inter) font, under the [SIL Open Font License](android/app/src/main/assets/Inter-OFL.txt).

The code is free software under the [GNU General Public License](LICENSE), version 3 or (at your option) any later version. The models, libraries and font keep their own licenses.
