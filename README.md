# Relay TV

Relay TV is a free Android TV player with a Hebrew, remote-first interface. Bring your own authorized M3U playlist, file or Xtream Codes account.

## Install

Download the signed public APK from **Releases**, open it on your Android TV and choose **הגדרות → מקורות ופלייליסטים** to add your source. The public application ID is `tv.relay.player.community`. It can coexist with the personal test editions. Android 6.0 (API 23) or later is required. Telegram sign-in requires Android 8.0 (API 26) or later. In **הגדרות → חיבורי קטלוג ו־Telegram**, choose **התחברות ל־Telegram**. Enter your phone number or scan the pairing QR code from Telegram on your phone. Complete any verification Telegram requests. Your session is saved on the TV.

## Use Relay TV as the TV home screen

Open **הגדרות → מסך הבית של הטלוויזיה → הגדרת Relay TV כמסך הבית** and confirm the choice in Android. Press Home to return to Relay TV. The same menu opens other installed TV apps, device settings, and the system home-app selector to restore your previous launcher. Availability of the system selector depends on the device.

## Watch and browse

* Live channels are grouped across compatible duplicate feeds. Playback prioritizes feeds with an archive and can switch to an alternate feed after a failure. Press Menu during playback, or open programme details and choose **מקורות השידור המתנגן**, to see the playlist, original feed labels, current source and the latest reported failure per source for this playback. Schedules and catch-up availability depend on the provider.
* During live TV, press Up or Down to open the channel list and the highlighted channel's guide together. Highlighting a channel keeps the current stream playing. Press OK on a channel to tune.
* During live or catch-up playback, press OK to pause and press OK again to resume. Dedicated Play, Pause and Play/Pause keys also work. INFO opens the guide.
* In the guide, Right moves to the previous programme and Left to the next. Short OK on a browsed programme opens details. Hold OK on an eligible past programme to start its replay. Back returns to the stream. Outside the guide the horizontal arrows control seeking.
* Choose up to three countries or categories per source under **הגדרות → עדיפות במדריך השידורים**. The first choice is the highest priority. Cached listings cover up to seven days before and after the current time, subject to the source. A shared XMLTV feed can require one complete download per refresh. The parser stores only matching programmes. On-demand viewing is available for other channels.
* Movies, series, episodes, discovery and Telegram are separate from live TV. Add your own authorized playlist. The signed Community APK supplies the Telegram application registration for everyone who installs it.

## Transit

**הגדרות → תחבורה קרובה** controls location, position, size, type and colour. Android requests foreground location permission when automatic location is first used. A manual place overrides it. IP fallback estimates a city and can be inaccurate for nearby departures. In corner mode stations rotate. In edge mode the display shows the nearby stations together and reserves space for the video and player controls. Transit data and local charts depend on operator coverage.

## Build and verification

Install JDK 17 and Android SDK platform 35 with Build Tools 35.0.0. Point `ANDROID_HOME` at the SDK. With the included Gradle wrapper, run:

```sh
./gradlew testDebugUnitTest assembleRelease
```

The unsigned APK is written to `app/build/outputs/apk/release/`. Sign it using Android Build Tools before installing. Maintainers keep signing keys outside this repository. For an official release, supply `RELAY_TELEGRAM_API_ID` and `RELAY_TELEGRAM_API_HASH` through the private build environment and run `./gradlew -PrequireTelegramRegistration=true testDebugUnitTest assembleRelease`. The release check rejects a missing registration. The public source and ordinary CI builds omit both values. Registration values distributed in an APK can be recovered. Every user authorizes their own Telegram session.

The code is under `app/src/main/java/tv/relay/player` and `app/src/main/java/tv/relay/transit`. Bundled public transit indices and the legal notices included in the APK are under `app/src/main/assets`. Unit tests are in `app/src/test`.

## License and privacy

Relay TV's original code is source-available. The license grants free use and sharing of unmodified official releases. GitHub-hosted forks are permitted under GitHub's terms. Additional permissions for modifications or derivative distribution require the rights holder's agreement, subject to mandatory law. Read [LICENSE.txt](LICENSE.txt), [PRIVACY.md](PRIVACY.md) and [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md). Third-party licenses remain applicable to their respective components.

## Releases

Publish user-facing updates as stable patch releases with a higher Android version code and an edition-specific signed APK so installed TVs can discover them in Settings.

See [CHANGELOG.md](CHANGELOG.md) for user-facing changes. The public release contains no channel subscriptions, personal playlists or user sessions.

## Update on the TV

Open **הגדרות → עדכון גרסה**. The player checks the latest stable GitHub Release for its edition. Select **הורדת העדכון**. Android may ask once to allow installations from Relay TV, then asks you to confirm the package update. Your playlists and settings stay in place. The Community APK checks the public repository anonymously.

### Phone settings on the local network

Open Settings → הגדרות מהטלפון · QR and scan with a phone on the same home LAN. Keep the dialog open while making changes. The temporary HTTP session binds to the active Wi-Fi or Ethernet private IPv4 address, accepts peers on its subnet and expires after 15 minutes. Use a trusted network when entering credentials. Closing the dialog stops the listener. Android permissions, launcher selection and update installation are confirmed on the TV.
