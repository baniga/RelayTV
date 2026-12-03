Relay TV 0.1.0 is a **test build for Samsung TVs from 2025 (Tizen 9.0)**. It is separate from the Android TV release.

- Bring your own authorized M3U or Xtream source. No channel list, account credentials or subscription is included.
- Hebrew RTL interface and D-pad navigation, XMLTV programme guide, channel grouping, alternate-feed fallback and catch-up where supported by the source.
- Tested in Chromium 120 with synthetic M3U, Xtream and XMLTV sources, plus HTML video playback and mocked Samsung AVPlay. Installation and playback on a physical Samsung TV have not been verified.

**This ZIP is not installable.** It is the runtime input for Samsung Tizen Studio. Extract it and build/package it as a WGT using a Samsung author and distributor certificate profile covering your television's DUID. See [Samsung’s signing guide](https://developer.samsung.com/smarttv/develop/getting-started/setting-up-sdk/creating-certificates.html) and [the Tizen CLI guide](https://developer.samsung.com/smarttv/develop/getting-started/using-sdk/command-line-interface.html). The Samsung Store approval process is separate.

No development tree, source maps or Android code are included in this tag. The packaged Web runtime JavaScript can be inspected.
