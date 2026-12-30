# Changelog

## 2.23
- The edge bar uses Edgewise's own window by default, because some phones keep taking its accessibility window away. If an Allow button in Chrome or another app ignores your tap, choose Hide for a minute in the Edge bar notification
- Drawing the bar through accessibility is still there, now off: Settings, Edge bar, Touch, Let permission questions through
- The bar is drawn anew whenever a car or other screen connects or disconnects
- The bar is always sized for and placed on the phone's own screen, also with Android Auto connected
- New button in the Edge bar notification: Bring the bar back. No need to force close Edgewise
- Share what happened also lists those moments and how many screens were connected

## 2.22
- Fix: Android can remove the bar's accessibility window without telling Edgewise. Edgewise now notices that the bar is no longer drawn and draws it again, or uses its own window if that keeps happening
- Share what happened also says what the bar was doing when it went missing

## 2.21
- Fix: after Android closed Edgewise in the background, the restart could crash and the edge bar stayed away until you opened the app. The bar now shows first, and the rest follows once Android allows it
- Fix: Edgewise gestures (accessibility) coming back also brings the bar back
- Fix: while the screen is on, Edgewise checks every 10 seconds that the bar is there and puts it back if its window is gone, or if it stayed hidden after a game or video in landscape
- Settings, Edge bar, Place shows when Edgewise last stopped and why, with a button to share it

## 2.20
- Settings redesigned: five tabs at the bottom (Edge bar, Panel, Search, Actions, General), each with its own pages at the top. Shorter texts, no setting removed
- A settings search result opens on its tab, with the setting framed
- The Lens button always opens the Google app's own Lens screen, whatever was chosen before. Another way in is used only if the phone refuses that screen
- Choose what the Lens button does, for a tap and for press and hold: Google Lens, take a photo first, choose a picture, your last screenshot, just the camera, or ask each time

## 2.19
- Fix: the bar could disappear when drawn through Edgewise gestures. If that doesn't work, it now uses Edgewise's own window again, and looks again for the unlock in case the phone doesn't announce it
- Settings, Bar shows how the bar is drawn right now

## 2.18
- With Edgewise gestures (accessibility) on, the edge bar is drawn through it, so Chrome and other apps accept taps on their camera and other permission questions. It then waits for the unlock instead of showing on the lock screen. Settings, Bar, Let permission questions through
- Hide for a minute, in the Edge bar notification, for when accessibility is off

## 2.17
- Missed calls go once you've seen them in the Phone app, and, with notification access, once their notification is gone
- Smaller search bar with its buttons inside it. Settings, Panel, Search bar: size, buttons inside or beside it, which buttons show, and a field that stays hidden until you type
- Missed calls and events sit at the top of the screen and read downwards, with the apps kept by the search field. Can be switched back

## 2.16
- Rearrange pins: press and hold a pin, choose Rearrange pins, then drag them or tap one and then its new place. Also under Settings, Panel
- Clipboard: a button next to the search field, and a tool you can search for, pin or put on a gesture
- It lists copied text and screenshots from the last two days. Tap to copy, press and hold to pin, share or delete, swipe or tap × to remove, Clear all keeps pinned items
- The clipboard list stays on the phone and is never in a backup

## 2.15
- Settings search says where each setting is (page and heading), shows its current value, and finds whole pages
- Opening a result scrolls to the setting and frames it for a few seconds, also when the same name is used on several pages

## 2.14
- Remove a missed call or event from the panel with a sideways swipe or its cross. It stays in your calendar and call log; bring it back under Calendar.
- Recent apps show your latest apps as they are, also when they are pinned or usual for now. "Show everything once" brings back the old way.

## 2.13
- Copying a link no longer fetches that site's icon, which told Google the site's name
- Privacy text also mentions site icons; licence added

## 2.12
- Adjustable padding for one-handed use, also for the keyboard and All apps

## 2.11
- Tools: screenshot, screen recorder, flashlight, compass, level, ruler, stopwatch, coin, dice, random number and more
- Key height, row spacing, and a keyboard that waits for a tap
- Pinned apps no longer appear again under recent apps

## 2.10
- Rows, columns and number of items per section, up to what fits on the screen

## 2.9
- "Usual for now": suggestions learned from the time of day
- Actions for copied text
- Public transport, cycling and walking in Google Maps

## 2.8
- Faster search and far less work in the background
- Fixed a crash with saved typed actions, and percentages such as `100-10%`

## 2.7
- Several currencies at once, calendar ranges, and settings per app

## 2.6
- Tap the bar to open the panel; opens Google Lens directly

## 2.5 and earlier
- Edge bar, full-screen panel, search, typed actions, aliases, Spotify library, themes, built-in keyboard and notification counts
