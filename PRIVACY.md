# JustAGallery privacy policy

_Last updated: 20 December 2026 (version 2.0)_

JustAGallery works fully offline. It has no internet permission, no ads, no analytics, no crash reporting and no
accounts. Its developer, Kinetix Droid, collects and receives no data about you or your photos, and nothing the app
does ever leaves your phone unless you choose to share it.

## What the app uses, and why

- **Photos and videos** are read to show, organise, search and edit them. Your originals change only when you ask
  (for example, when you move an item to the Bin or rename it). Edits, collages, GIFs, trimmed videos and saved frames
  are written as new files in `Pictures/JustAGallery` or `Movies/JustAGallery`.
- **Media location** (a photo's GPS tag) is used to show that a photo carries a location and to keep it in edited
  copies. When you use *Share*, the app can remove location and camera details first.
- **Camera** permission is optional and used only for the *Intruder Selfie* in the Private Vault. If you turn it on, a
  front-camera picture is taken after wrong PIN attempts and stored, encrypted, inside the Vault. It is never sent
  anywhere. The *Take photo* button simply opens your phone's camera app.
- **Private Vault** files, thumbnails and the item list are encrypted on the device with a key protected by the Android
  Keystore. Your PIN is stored only as a salted, deliberately slow hash. Uninstalling the app or clearing its data erases
  the Vault and its key; there is no recovery, and no copy exists elsewhere.
- **Face and fingerprint unlock** is handled entirely by Android. The app never sees your face or fingerprint.
- **Screenshots.** While the Vault or Guest Mode is open, the app asks Android to block screenshots, screen recordings
  and the Recents preview.
- **App settings, favorites and a cache of your library's file list** are stored in the app's private storage on your phone.
- **WhatsApp Statuses** reads only the folder you choose with the system folder picker, and only copies a status when
  you tap Save.
- **Backups and sharing** happen only when you choose them. A `.jgv` backup is encrypted with the password you set, and
  goes only where you save it. Anything you share goes to the app you choose.

## Data we collect

None. There is no server to send data to.

## Children

The app has no accounts and collects no personal information from anyone, including children.

## Changes

If this policy changes, the new version will be published in this repository with a new date.

Source code: https://github.com/kinetix-droid/JustAGallery

Contact: https://github.com/kinetix-droid/JustAGallery/issues
