# Time apps design guide

The shared look of Crescendo's "Time" apps: a playful neon-night sign on top of a calm One UI style layout. Not "office-y".

This folder stands on its own. Copy the whole of `docs/design/` into another app's repository and follow it there. It began as TailPrint Time's `docs/DESIGN.md` and adds what Attendance Time built on top.

| Attendance Time | TailPrint Time |
| --- | --- |
| <img src="sign-attendance.jpg" width="300" alt="Attendance Time neon sign"> | <img src="sign-tailprint.jpg" width="300" alt="TailPrint Time neon sign"> |

![Phone home page in light and dark, with the update warning](example-phone.jpg)

![Desktop, tablet and phone layouts with the update warning](example-window.jpg)

The people and computers in the pictures are made up. The first picture still has an older, shorter fade; see "example-fade.jpg" below for the current one.

## Rules that matter most

1. The whole neon sign always shows, with the round glow on the wall complete. Shrink it, never crop it.
2. Light and dark both, following the device.
3. Nothing cut off or squeezed in a small window. What does not fit beside something goes under it.
4. No visible scroll bars in desktop windows.
5. Show mockups and get a yes before building a change to the look.

## Colour

| Token | Light | Dark |
| --- | --- | --- |
| page | `#F6F4FB` | `#000000` |
| card | `#FFFFFF` | `#18181E` |
| card edge | none | `#292930` |
| text | `#181820` | `#F5F5FA` |
| secondary text | `#5F606E` | `#9696A6` |
| accent, for fills and icons | `#00A0E6` | `#3CBEFA` |
| accent, for text and links | `#0A74B8` | `#3CBEFA` |
| divider | `#E8E6F0` | `#2C2C36` |
| chip and soft button | `#ECF0FC` | `#222634` |
| dashed outline | `#BEC4D8` | `#464C60` |

`#00A0E6` is too pale to read as small text on white, so text and links use `#0A74B8` in light.

Gradients run from the top left to the bottom right (the main button runs left to right):

| Use | From | To |
| --- | --- | --- |
| main button, icon tiles, progress bars | cyan `#19CDF5` | blue `#2E78FF` |
| switches' tiles, unknown or attention | orange `#FF8E38` | pink `#FF5478` |
| done, good | green `#3DDC97` | teal `#12A58C` |

Status: online and switch on `#30D178`, error `#F25C6A`.

## Type

Inter (free, SIL Open Font License; ship the font file with the app), else the system sans.

| Text | Size and weight |
| --- | --- |
| Page title | 20 to 22, bold. Desktop pages: 29, bold |
| Section header | 17 to 20, semibold |
| Card title | 17, semibold |
| Body | 15 to 16 |
| Caption | 12 to 14, secondary colour |

## Shape and parts

- **Typed names stay on one line.** Anything a person typed (names of rooms, people, phones, computers) never wraps or pushes the layout: it ends in "…". See [Long names](#long-names).
- **Cards:** rounded, 28 radius on phones, 24 on desktop and tablet (TailPrint Time's [big Android screens](#android-big-screens-tailprint-times-layout-still-being-tested) keep 28). A very soft shadow in light, none in dark.
- **Section header:** bold, left aligned, with an optional tinted chip on the right (such as `+ Add`).
- **Main button:** full width pill, 56 to 64 high, cyan to blue, white bold text with an icon.
- **Other buttons:** pills. Soft tint with accent text (small), quiet grey (second choice), warm tint with orange-brown text (delete).
- **Icon tiles:** rounded squares of 46 to 52, corner about 30 % of the side, gradient with a white line icon.
- **Line icons:** 24 grid, stroke about 1.9, round caps and joins.
- **Switches:** 54 by 30, green when on.
- **Suggestions while typing:** a rounded list (20 radius, hairline edge) right under the field, five at most. Each row has the photo (rounded square, 44 to 48; initials without one), the name with the typed part in accent text, and a caption that tells namesakes apart. It floats over the page on desktop and pushes content down on phones and in dialogs.
- **People in lists:** their photo as a rounded square (36 on desktop, 42 on phones), initials until it loads or without one, an orange edge for unknown people. Load only rows near the screen.
- **Status beside a name** (a time, "Not seen", "By hand") stays on one line; the name is what shortens. A grid of names uses columns at least 270 wide, so names still read.
- **Status dots:** green for counted, grey for not seen. In Attendance Time an orange dot also marks a count made after a session was opened again, on screen and in the Excel file.
- **A main button that cannot be used** turns quiet grey with secondary text and no icon, and its words say why ("End time has passed", "Session has ended").
- **Adding to a list:** a dashed `+ Add another …` card at the end. Never empty placeholder rows.
- **Touch targets:** at least 44, also where the button looks smaller.
- **Support card:** real PayPal, Ko-fi and Reddit logos on white rounded chips, the same in light and dark.

## Moving between pages

On the phone, a page that is opened slides in from the right over the one before it, and going back slides it out to the right, both in 300 ms. The page underneath moves a quarter as far. A page you go back to is where you left it. Between pairing and home the two only fade.

## Picking from a short list

Choosing from a short list (such as the room) opens a panel from the bottom of the screen.

- The section header has a chip, "Choose room". The chip and the card both open the panel; the card's arrow points right.
- The panel has 30 corners at the top and is at most 560 wide. It holds the question as its title, the choices, and one line of help. A tick marks the current choice. Choosing, or tapping outside, closes it.
- A panel from the bottom slides up into place over 250 ms while the page behind it dims, and slides back down over 200 ms however it is closed. This goes for every menu that opens from the bottom. Turning animations off in the system turns this off too.
- On the phone the panel reaches the screen's bottom edge and keeps its content above the navigation bar. A dialog must draw behind the system bars for this (`decorFitsSystemWindows = false`), or Android leaves a strip of the page showing under the panel.

## Picking days

Choosing dates of one month (such as which days to export) is a box with:

- Two pills side by side, "All days" and "Chosen days". The calendar shows only for the second.
- A row of seven round weekday buttons, Monday first. Tapping one takes, or lets go of, every such day of the month.
- The month as a grid with round dates, 44 high (36 in a low window). A small accent dot marks dates that have data. Chosen weekdays and dates fill with the main gradient.
- One bold line that says the choice in words, such as "5 days: every Sunday, Fri 25".
- The main button names the count, "Save 5 days", and is off while nothing is chosen.

## Long names

Applies to all text a person typed, wherever it is shown. Text the app wrote itself may still wrap.

- One line, ending in "…". On a line of its own, it takes the space there is (phone) or at most 30 characters' width, whichever is less (desktop and tablet: `max-width: min(100%, 30ch); white-space: nowrap; overflow: hidden; text-overflow: ellipsis`).
- Inside a sentence on a phone, cut after 29 characters and add "…", so the sentence stays readable.
- On desktop, pointing at a cut name shows all of it.
- The full text is kept: in the field where it is edited, in exports such as Excel, and in the data.

## Layout

### Phone

- The sign fills a square at the top, as wide as the screen, and fades into the page colour. The fade is long and soft: it starts just under the middle drawing, passes over TIME and reaches the page colour at the bottom edge of the square. TIME stays readable but partly washed out. No black band and no visible line, in light or dark.

  ![The soft fade in light and dark](example-fade.jpg)

  - The fade is in the page colour, from 0.70 of the sign's height down to 1.00, the bottom edge. Its strength is `3t² - 2t³`, with `t` from 0 to 1 over that range. The last 2 px are solid page colour.
  - The top of the lettering stays at least 8 dp below the status bar.
- Scrolling folds the sign into a pinned title bar with a centred title: `Name [small icon] Name`. "Collapsed" goes from 0 (the whole sign) to 1 (only the title bar is left):

  | What | When |
  | --- | --- |
  | sign's opacity | `1 - collapsed / 0.55`, so it is gone at 0.55 |
  | status bar icons turn dark (light theme) | above 0.30 |
  | title bar and title fade in | from 0.45 to 0.80 |

  The fade stays on the bottom edge while the sign moves slower behind it (parallax).
- **The small icon** in the title is 34 dp: the neon picture on a transparent background, with no circle or tile behind it. In light, the neon itself has a thin dark edge (`#0B2A3C`, about half a dp around the tubes, under the picture) so it reads on the light bar. In dark it has none.
- One short tagline under the sign, then the main button.
- One column, at most 600 wide.

### Desktop and tablet

- Sidebar (about 236 wide): the sign in a rounded black tile at the top, then pages, each with a small icon tile. The open page is a card with a gradient tile. The computer's name sits at the bottom left, with the app's version under it ("Version 1.2.0"). A long name stays on one line and ends in "…". A connected helper shows only the server's name beside a green dot; a lost one shows a hollow ring and "Not connected". On a low screen the pages sit closer together, so the sign stays large.
- Status pages lead with a big card.
- On a tablet held upright, the sign goes on top as on a phone and the menu becomes a bottom dock.
- Check narrow and low windows, down to 640 by 520 and 588 by 364.

### Android big screens (TailPrint Time's layout, still being tested)

This is how TailPrint Time lays out tablets and Samsung DeX. It has been checked in an emulator only, not on real DeX, and may still change. It comes from [TailPrint Time pull request 29](https://github.com/Crescendo-BLYAT/tailprint-time/pull/29).

One APK. The layout follows the window's size only, never the device model, and rearranges as the window is resized. All sizes are in dp, after scaling.

| Window, checked in this order | Layout |
| --- | --- |
| at least 600 wide and 720 high, and taller than wide | **dock**: sign on top as on a phone, menu along the bottom |
| at least 720 wide and 480 high | **side**: sign and menu at the side |
| at least 600 wide and 720 high | dock |
| anything smaller | phone layout (from 720 wide the sign sits beside the page) |

- **Side menu:** 260 wide, padding 16. The whole sign in a black square of 228 with 24 corners, shrinking to 140 on low windows (window height minus 250). Items at least 56 high, 20 corners, a 36 icon tile with 11 corners, 15 bold text. The open page is a card with a gradient tile. The version at the bottom.
- **Dock:** a floating pill, 36 corners, a 1 edge in the divider colour, elevation 6, 16 above the navigation bar. Two items, 200 wide and at least 52 high; the open one has the chip colour. The page leaves 104 free under it.
- The menu stays on every page it lists.
- **Home:** two equal columns, 24 apart, once the page beside the menu is at least 600 wide. At most 1200 wide with two columns, 600 with one. Side edges at least 20.
- From 640 page width the update warning lies flat, with the button at the right. In the side layout it comes first.
- In the dock layout the sign is at most 42 % of the window's height, with the same fade as the phone. Pages with one column are at most 720 wide.
- **Very big windows** are drawn larger: the smaller of width / 1440 and height / 760, kept between 1 and 1.4 (about 1.3 in a maximised DeX window on a 1080p screen).
- **Print window:** two columns, at most 720 wide. It and the bottom sheet are not scaled.

**Open difference:** these screens keep the phone's 28 card corner, while this guide gives desktop and tablet cards 24. Neither has been chosen for Android big screens.

### Web

Follow the phone layout: the sign in a square hero, at most 600 wide, a title bar that appears once the sign has scrolled away, and tabs at the bottom if the app has sections.

## The neon sign

A dark brick wall with a round light on it, fading to black at the edges. From top to bottom:

1. The app's name in a white, joined-up script neon with a pale blue glow.
2. A line drawing for what the app does (clock, printer), in cyan neon, with a coffee cup in it and amber steam.
3. `TIME` in thin spaced capitals, red-orange neon that lights the wall around it.

To draw neon tubes in SVG, stack the same paths four times with round caps, from back to front:

| Layer | Stroke width | Opacity | Blur (on a 200 grid) | Colour |
| --- | --- | --- | --- | --- |
| wide glow | 3 × | 0.6 | 14 | tube colour |
| near glow | 1.7 × | 0.7 | 4 | tube colour |
| tube | 1.05 × | 1 | none | tube colour |
| hot core | 0.42 × | 0.9 | none | white |

Tube colours: cyan `#25C9FF`, amber `#FF9A3C`, green `#35E67F`, white `#EAF6FF`.

## Icons

| Where | What |
| --- | --- |
| Phone app icon | The clock and cup alone on the brick wall, the whole ring inside the icon shape (ring 252 across in a 432 picture). Android shows only the middle 288 of a 432 picture |
| Desktop sidebar | The whole sign: name, drawing and TIME |
| Program file, window, taskbar, tray | A flat sticker of the middle drawing with the red cup, dark outline so it reads on light bars |
| Phone notification | The same drawing in one colour |
| Collapsed title | The neon clock on a transparent background, nothing behind it; a thin dark edge on the neon in light |

Sticker colours: cyan `#1BCBF2`, outline `#0B2A3C`, cup red `#FF2F48`, steam orange `#FF9A1F`.

Ready-made: [Attendance Time sticker](sticker-attendance.svg), [TailPrint Time sticker](sticker-tailprint.svg).

## Drawn icons

Where a person picks or recognises a thing by its picture (such as a room), use our own drawings, not the system's emoji. The line icons on gradient tiles stay as they are for menus, buttons and settings.

![The drawn icons in light and dark](icons.png)

The SVG files are in [icons/](icons/). Copy them as they are.

| Part | Rule |
| --- | --- |
| Grid | 48, with 2 more on every side for the white edge (`viewBox="-2 -2 52 52"`) |
| Outline | `#0B2A3C`, 2.4 wide, round caps and joins. Small inner details 1.8 to 2.2 |
| White edge | the whole drawing once more underneath, in white, each stroke 5 wider |
| Fill | flat, no gradients or shadows: cyan `#1BCBF2`, red `#FF2F48`, orange `#FF9A1F`, yellow `#FFD21F`, green `#3DDC97`, teal `#12A58C`, blue `#2E78FF`, pink `#FF5478`, violet `#8B6CF0`. Grey, brown and skin tones only where the object needs them |
| Shapes | one object, or two at most, chunky and filling most of the grid. A few large details, nothing thinner than the outline |
| Light and dark | the same file in both. It sits on a tile in the chip colour; the white edge keeps it clear on dark |
| Size | drawn 34 to 36 on a tile of 46 to 50. Never under 28 |

**Stay neutral.** No religious symbols or places of worship (no cross, mosque or praying hands), and nothing else that takes a side.

Where people may also type an emoji, keep that: store the emoji, show our drawing when there is one and the emoji itself when there is not.

## Update warning

Shown on the first page when a newer release is out. It is the same pastel red in light and dark, so it is not missed.

- Card: fill `#FFD3D6`, 2 px edge `#F59AA2`, title `#4A1015`, text `#6D262D`.
- Button: `#B3262F` with white text, "Get the update".
- Title "Version X is out", then "You have Y."
- Sign: [warning-sign.svg](warning-sign.svg), a yellow rounded triangle with a brown outline and a near-black exclamation mark. Do not use the emoji or a red triangle.

<img src="warning-sign.svg" width="96" alt="Yellow warning sign">

### Check for updates

The server's Settings page has a small **Check for updates** button at the end of the Version row ("Version X" with the app name under it). It reads **Checking…** and is disabled while it asks. On Windows a toast says the answer, and a newer version also puts the warning at the top of Settings. On Android it opens the Update page, whose Back returns to Settings.

### Update page

On Android, "Get the update" opens a page in the app (slides in like any other).

- From the top: a card with the app's sign as a rounded 58 to 64 tile, "Version X", and "You have Y · N MB"; one centred caption; then each missed version, newest first, with its number, a tinted "New" chip and the date over a card of points.
- One main button stays at the bottom, clear of the navigation bar or dock: **Download**, then **Install**. What scrolls under it fades into the page colour over the 48 above the button, never a hard cut; scrolled to the end, the last card is clear of the fade.
- While downloading, the button is the progress bar: a tinted pill filled with the main gradient from the left, "Downloading… 46%" in accent over the tint and white over the fill.
- When the download ends, Android's own install box opens. A failure is one short line over the button.
- On tablets the page is at most 720 wide, with a "‹ Back" pill beside its title.

A check made while a release is still getting its files does not count towards any "once an hour" or "once a day": the next one asks again.

### Update window on Windows

So far only TailPrint Time has this. Attendance Time's "Get the update" on Windows still opens the Releases page.

- "Get the update" opens a window of its own, 520 by 600, fixed, on top of the app.
- From the top: the page title "Update", "Version X is out. You have Y.", then one rounded card with every missed version, newest first: number and date in bold, then its points. It scrolls with the wheel and has no scroll bar.
- One main pill at the bottom: **Download**, then **Downloading 46%** with a progress bar above it, then **Install**. A short line above it says what happens, such as "Windows asks for permission, and TailPrint closes while it updates."
- Offline or a damaged download: one short line and **Try again**.
- Closing the window does not stop the download.
- Not yet like the Android page: no app sign card, no "New" chips, no fade, and the progress is not inside the button.

## Where the apps differ today

Each app keeps its current values until its look is next worked on, then moves to this guide.

| What | Attendance Time now | This guide |
| --- | --- | --- |
| page, dark card | `#F4F4FB`, `#18181D` | `#F6F4FB`, `#18181E` |
| text | `#14141C`, `#F5F5F8` | `#181820`, `#F5F5FA` |
| phone card corner | 24 | 28 |
| main gradient | `#19CDF2` to `#2A72FF` | `#19CDF5` to `#2E78FF` |
| dark secondary text, dark accent | `#A5A6B3`, `#43B9F7` | `#9696A6`, `#3CBEFA` |
| dividers, chips, dashed outline, orange and pink | slightly different shades | the values above |

| What | TailPrint Time's earlier guide | This guide |
| --- | --- | --- |
| secondary text | `#70707F` | `#5F606E` (easier to read) |
| text links in light | `#00A0E6` | `#0A74B8` |

## Keeping it the same

When the look changes in one app, change this guide there, then copy the folder to the other apps.
