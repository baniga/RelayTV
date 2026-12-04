# Release history

## 1.14.8

* Use programme timestamps for rolling HLS archive windows. Reopen time-shifted streams at the selected point when seeking or resuming.
* Monitor H.264 playback in shift-mode archives. Switch a stalled decoder to the built-in VideoLAN software decoder at the current programme time.

## 1.14.7

* Live TV opens on the 16 most watched channels. Successful live tunes are counted once and kept across restarts and in-place updates. All channels, favorites and categories remain available.
* Catch-up HLS accepts non-IDR frames and stops retrying denied archive requests. The player clears the previous picture and displays the provider error when all archive sources fail.

## 1.14.6

* Recover a frozen live H.264 decoder inside the player and report the active decoder in the source menu. Live HLS also supports non-IDR I-frames. Frame cadence can still vary by stream and device.

## 1.14.0

* Check GitHub Releases and install a signed update from TV settings. Verify the edition, signing certificate, version and published asset digest before handing the package to Android.
* Start live channels at the live position advertised by the stream. Display buffering and recover when a live source never renders its first video frame.

## 1.13.0

* Open playback source diagnostics from the programme details or the remote Menu key during playback. See the selected playlist, the available feed order and each feed’s last observed failure. A brief notification identifies automatic fallback.

* The TV Home role can be selected in Settings on supported devices. Home returns to Relay TV, with access to TV apps and device settings. M3U imports recognize playlist-wide catchup-type and explicit zero archive days.

## 1.12.2

* The Hebrew navigation menu opens on the right. Use Left to move to content and Right to return from its nearest edge.

## 1.12.1

* The signed Community APK includes Relay TV’s Telegram application registration. Choose **התחברות ל־Telegram** to sign in on the TV with your own account. Existing Community installations can update in place.

## 1.12.0

* Unified settings in the left navigation. Sources, account connections, EPG priorities, transit and legal information are accessible from one place.
* Live channel logos and the programme guide now open together. Browse past and upcoming listings on the focused channel while the original channel plays, then jump to an available replay.
* Per-source guide preferences support up to three countries or categories. The player persists selected listings in SQLite, retaining available programmes in a rolling two-week window.
* Automatic foreground device location, manual override and clearly identified approximate location. Transit supports a rotating corner tile and four full-edge positions. The video area is resized for an edge display.
* Route badges use operator colours when available. Timetable-only departures have an approximation marker.
