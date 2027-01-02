# Electric Eel

<p align="center" style="margin-top: -2em;">
<a href="https://discord.gg/vDuSpJEDrW"><picture><source height="24px" media="(prefers-color-scheme: dark)" srcset="/assets/icons/Discord.png" /><img height="24px" src="/assets/icons/Discord.png" /></picture></a>
<a href="https://t.me/electric_eel_en"><picture><source height="24px" media="(prefers-color-scheme: dark)" srcset="/assets/icons/telegram.png" /><img height="24px" src="/assets/icons/telegram.png" /></picture></a>
<hr style="display: inline-block; width: 100%; border: 1px dotted #ff00cc;">
  
## About this fork
This is my own personal fork, made for my own use. I won't be providing builds or APKs of it: anyone who wants to try these changes will need to compile an APK themselves, from the `forbidden-fruit` branch. The downloads under [Installation](#installation) are the original Electric Eel, without the features below.

Some of the additional features are experimental, and some of them will never be added to upstream Electric Eel.

## Additional features in this "forbidden fruit" fork
- Automatic video preset like YouTube's Auto: the best quality the device and display play (resolution, then frame rate, then HDR on HDR displays, then the codec preferred), one size lower for a video that keeps buffering, and back up a size at a time after two minutes without buffering on a line fast enough (Settings > Player > Video > Video presets, with Automatic: codec preference and Automatic: max resolution, greyed out unless Automatic is chosen). HDR videos can have a codec preference of their own, e.g. AV1 for all but HDR in VP9, on a box and display that play HDR in both (Automatic: codec preference for HDR). Automatic goes no higher than the display modes Android lists, or 4K, 1440p or 1080p for a box set to a lower output than the TV. The presets' former "Disabled" is now "Default"
- Automatic audio format: the best audio each video has, by the codec preferred (Opus or AAC) and then the bitrate, with Surround sound as an option (Settings > Player > Audio; Default stays the default). Prefer Voice boost and Prefer DRC apply to it too
- Audio button in the player, like the Audio menu of YouTube's player: Voice boost, Stable volume (DRC), surround sound, codec preference and audio language, applied at once and kept for the next videos (Setup player buttons, off by default)
- One-time sleep timer: pauses in 15, 30, 60 or 90 minutes or at the end of the video, whatever keys are pressed till then, with the volume fading out over the last 30 seconds; a key pressed while it fades turns it off (Advanced playback settings in the player, or Settings > Player > General > Sleep timer, beside the one that pauses when the remote isn't used)
- Channel settings: a video quality, Voice boost, Stable volume or surround sound for one channel only (Advanced playback settings in the player > Settings of this channel; the list is in Settings > Player > General > Channel settings)
- Night mode: between the hours set, Stable volume, a volume limit and optionally SDR instead of HDR (Settings > Player > General > Night mode, off by default)
- Go back on resume: a resumed video starts 5 or 10 seconds before the place it was left at, or by how long ago that was (Settings > Player > General > Seek options, off by default)
- A message when the quality is lowered for buffering, e.g. "Buffering: lowered to 1440p"
- The controls bar can show the ending time and the remaining time together, "Ends at 12:15 PM • Remaining: 2:35 • 10:00", a "•" before the total time in the Modern skin (on a live stream, "Behind live: 0:05" instead) (Settings > Player > Time options)
- The player can show the date ("Sat Dec 12") under the top right corner clock, off by default (Settings > Player > Time options > Top right corner date)
- Buffer before playback: 5 or 10 seconds loaded before a video starts, for a box whose first seconds load too slowly; after 9 seconds it stops waiting for more than the player needs to start, and Shorts, live streams and card previews don't wait. A video that stalls refills as much once before its quality is lowered (Settings > Player > Video, 2.5 seconds by default)
- Live stream buffer: how far behind live a stream plays, by its latency mode (Automatic: 15 seconds for normal latency, 6 for low, 3 for ultra low; farther, up to 30, for a stream that buffers again within two minutes), or always 30, 15, 10, 5, 3 or 2 seconds. A stream plays no nearer than its latency mode lets it: about 2 seconds for ultra low latency, 3 for low latency, 5 to 6 for normal (Settings > Player > Video, Automatic by default)
- Live indicator as a button (Setup player buttons, off by default)
- Shorts start from their beginning like YouTube, with Remember position of Shorts to resume them (Settings > Player > Misc options, off by default)
- Modern and Hybrid skins: YouTube's badges as chips on the cards ("New", "4K"), can be turned off (Settings > User interface > Card options)
- Modern and Hybrid skins: an optional "HDR" chip on the cards of HDR videos, shown about a second after a card is focused (from the formats the app fetches ahead anyway, no extra requests) or once the video was played. The last 500 HDR videos are remembered, so their cards show the chip again right after the app restarts. Only for HDR the device plays as HDR, on a TV that shows HDR: the option is hidden where none plays (e.g. a Shield) (Settings > User interface > Card options, off by default)
- Modern skin: the channel page header like YouTube's: the channel's avatar, @handle and subscribers, and a shortened description that opens in full in a side panel
- Modern skin: badges in the player for the playing tracks: resolution, HDR, frame rate, video codec and audio codec, can be turned off (Settings > Player > Show options)
- Modern and Hybrid skins: fast scrolling in the Channels list: hold Up or Down to speed up, Page Up/Down or Channel Up/Down to move a page
- Modern and Hybrid skins: choose where the player's controls open: play/pause (default), the seekbar, or the last button you focused (Settings > Player > General > Button options > Controls open on)
- Reset progress in the menu of a video with progress on it: no progress bar, and it plays from the start, without leaving your history (can be turned off with the other context menu items)
- Hold OK, or play/pause, for 2 seconds during a video with the player's controls hidden to turn the stats overlay on or off; a tap still does what the button does (Settings > Player > General > Stats overlay > Hold for stats: Off, OK or Play/pause, off by default)
- The stats overlay is shorter: short values share a row (e.g. "OkHttp / SABR / IPv4/IPv6"), and a row without a value isn't shown, nor AFR's while it's off (Settings > Player > General > Stats overlay > Full stats overlay brings the long one back, off by default). It also shows the container of the video and the audio, e.g. "mp4 / webm"
- On a live stream, the stats overlay shows its latency mode (and how long its segments are), how far behind live it plays, and how far the Live stream buffer sets it, e.g. "low (2s) / 6.4s / 6s (auto)"
- A live stream that buffers for 8 seconds says whose side it's on: the streamer's or YouTube's (the server has no new video yet; the quality isn't lowered for it), or the loading. The stats overlay shows how many times it stalled, and why the last time, e.g. "2 / stream late, 4.2s"
- Modern skin: the stats overlay's player button is "Stats for nerds" with a bug icon (outlined off, filled on), in place of "Developer options" and a bar chart
- Modern skin: the auto frame rate button shows "AFR" in the frame of the HQ one (was an HD sign), struck out while the AFR is off
- Settings logging: records which settings change and what changed them, to find out why one doesn't stay as set. Kept on the device, never sent (Settings > Debugging, off by default)
- Settings can be moved in the sidebar, like the other sections (Settings > User interface > Sidebar > Allow moving Settings, off by default)
- Modern and Hybrid skins: the sidebar's icons can stay in place when it opens, instead of moving up (Settings > User interface > Sidebar > Keep the icons in place, off by default)
- Search inside the page you're on can be turned off: the search button, box and mic then search YouTube in History, Subscriptions, Watch later and My videos too (Settings > Search > General, on by default)
- Try the next decoder when one fails: a video whose decoder can't start plays on the next one, usually the software decoder (Settings > Player > Developer options, off by default)
- Automatic takes the real format over YouTube's AI-upscaled one of the same resolution
- The HLS Premium formats aren't merged in when the video already has YouTube's own (DASH and SABR)

## Screenshots
![The app collage 1](./images/collage14.png)
![The app collage 2](./images/collage15.png)
![The app collage 3](./images/collage16.png)
![The app collage 4](./images/collage17.png)
![The app collage 5](./images/collage18.png)
![The app collage 6](./images/collage19.png)
![The app collage 7](./images/collage20.png)
![The app collage 8](./images/collage21.png)


## Video comparisons between SmartTube, SmartTube Beta, and Electric Eel
<table>
  <tr>
    <td width="50%" align="center">
      <b>Regular video</b><br>
      <a href="https://youtu.be/IjErYIyzDeU"><img src="images/regular-5s.png" width="100%" alt="Regular video"></a>
    </td>
    <td width="50%" align="center">
      <b>Livestream</b><br>
      <a href="https://youtu.be/c7PjOPakeDM"><img src="images/live-5s.png" width="100%" alt="Livestream"></a>
    </td>
  </tr>
  <tr>
    <td width="50%" align="center">
      <b>Low latency livestream</b><br>
      <a href="https://youtu.be/AEc5TQJRbWw"><img src="images/lowlatency-5s.png" width="100%" alt="Low latency livestream"></a>
    </td>
    <td width="50%" align="center">
      <b>Ultra low latency livestream</b><br>
      <a href="https://youtu.be/XJ779vOEkIA"><img src="images/ultralowlatency-5s.png" width="100%" alt="Ultra low latency livestream"></a>
    </td>
  </tr>
</table>

## Description
This is a personal fork of [Electric Eel](https://github.com/cygnusx-1-org/electriceel) with additional features, on the `forbidden-fruit` branch. Electric Eel is a fork of [SmartTube](https://github.com/yuliskov/SmartTube), and is a free and open-source media client for Android TVs and TV boxes.

## Features
- Hybrid, Modern, and Classic skins
- Ability to create themes with custom colors and gradients
- Ability to bi-directionally sync `Electric Eel` settings between devices using [electriceel-storage](https://github.com/cygnusx-1-org/electriceel-storage)
- Ability to control Home rows and their order
- Ability to add Subscriptions and individual subscribed channels as Home rows
- Ability to create non-local YouTube playlists again, but requires you to create a YouTube channel in each YouTube account
- Ability to move local playlists to YouTube
- Ability to autoplay music videos without autoplaying non-music videos
- Ability to play audio-only
- Ability to search with channels, my videos, playlists, subscriptions, and watch later 
- Working notifications
- Working subscription groups
- End of video cards
- Middle of video cards
- Frame by frame forward playback support
- Quick toggles
- Ability to exclude channels from individual hidden video types
- Ability to mute words censored in YouTube auto-captions
- Ability to re-order YouTube clients
- Ability to hide or mark various video types like Collabs, Watch later, Streamed, Live, etc 
- Ability to import and export playlists
- Filtering of channels via [AiSList](https://github.com/Override92/AiSList)'s lists
- Filtering of videos YouTube labels as made with AI
- Ability to hide Shorts in the Sports, Live, My videos, Gaming, News and Music sidebar sections
- Hide videos older than setting with period, sections and quick toggle
- Videos once marked as "Not interested" disappear in every row
- "Don't recommend channel" and "Not interested" are available in Gaming, Music, Sports, etc now
- Settings are per account
- Apply to copy all settings from one account to another
- Refactored Settings to use more cards in the Classic skin
- Keyword filtering that hides videos by the words in their titles
- Full-screen word picker for keywords and a Hide words item to the context menu
- Blocking videos in different sections by category
- "My videos" includes a rows section with a Shorts row after the videos
- Updates have a Cloudflare(cached GitHub) backup updates source, and can be made the preferred updates source
- View release notes with rendered markdown and images in app

### SmartTube Features
- Clean interface 
- SponsorBlock integration  
- Adjustable playback speed  
- 8K resolution support  
- 60fps playback  
- HDR compatibility  
- View live chat  
- Customizable buttons  
- Does not require Google Services  
- Helpful international community

### ❌ Limitations
- Not supported on phones and tablets  
- Comment functionality is unstable  
- Voice search and casting performance may be inferior to official apps, depending on your device  

## Installation

### Discoverium
You can install [Discoverium](https://github.com/cygnusx-1-org/Discoverium/), and then install `Electric Eel` via it.

[Discoverium](https://github.com/cygnusx-1-org/Discoverium/) now has `Android TV` support.

### LocalSend
A method of installation the first time is to use [LocalSend](https://localsend.org/).

### Downloader codes
<a href="https://play.google.com/store/apps/details?id=com.esaba.downloader&hl=en_US"><picture><source height="72px" media="(prefers-color-scheme: dark)" srcset="/assets/icons/Downloader.png" /><img height="72px" src="/assets/icons/Downloader.png" /></picture></a>

**8248268** `ElectricEel_stable_arm64-v8a.apk`

**5531853** `ElectricEel_stable_armeabi-v7a.apk`

## Updating

The app has a built-in updater. You only need to follow the installation procedure **once**. A few seconds after launching Electric Eel, it will notify you if there is any update and also show a changelog. It checks again once an hour while it's on the screen, and when it comes back to the screen after more than an hour, e.g. when the TV wakes up. You can disable automatic update checks or manually update in the settings under `Settings | Updates`.

If the installation fails, either your **disk space is full** or the update didn't download correctly; clear up space and try updating again (_Settings > Updates > Check for updates_).

## Donations
[<img src="./assets/badges/buymeacoffee_badge.png"
    alt="Buy me a coffee"
    height="80">](https://buymeacoffee.com/edgan)
[<img src="./assets/badges/patreon_badge.png"
    alt="Patreon"
    height="80">](https://www.patreon.com/cw/ElectricEel)

## Test hardware
- [Nvidia Shield Pro 2017](https://www.nvidia.com/en-us/shield/shield-tv-pro/)
  * 3gb RAM, 16gb storage, WiFi 802.11ac, Gigabit Ethernet
  * Android 11
- [FireTV Stick 4K MAX Gen2](https://www.bestbuy.com/product/amazon-fire-tv-stick-2nd-gen-4k-max-streaming-device-wi-fi-6e-ambient-experience-16-gb-free-live-tv-black/J39HW6PCWK)
  * 2gb RAM, 16gb storage, WiFi 6E
  * Android 11
- [Onn 4k Pro](https://www.walmart.com/ip/4K-PRO-STREAMING/18382213962)
  * 3gb RAM, 32gb storage, WiFi 6, 10/100 Ethernet
  * Android 14

## Device support
> [!IMPORTANT]  
> Starting in October 2025 new Amazon FireTV devices no longer run Android under the hood. Electric Eel will **not** be compatible with the Fire Stick 4k Select and newer devices which run Amazon's own VegaOS.

![Device support image](images/new/compatibility.png)
* **Supported:** all Android TVs and TV boxes (incl. All FireTV devices released before Oct. 2025, NVIDIA Shield & Chromecast with Google TV), even older ones with Android 7.0 (Nougat).
* **Not supported:** Smartphones, non-Android platforms like Samsung Tizen, LG webOS, Apple TV, etc.

### YouTube Data API key creation / YDAKC

Certain content filtering features require the YouTube Data API, and using it requires a personal key. The
ydakc command line tool allows you to create one after logging into your `Google` account.

See [YDAKC](https://github.com/cygnusx-1-org/YoutubeDataAPIKeyCreation/).

## Compatibility

Electric Eel requires Android 7.0 or above. It does not work on non-Android devices (incl. LG or Samsung TVs). On unsupported TVs, you can use a TV stick or TV box. Though this app technically runs on smartphones and tablets, it is not optimized for such and offers no official support!

It has been successfully tested on TVs, TV boxes and TV sticks that are based on Android, including:

- Android TVs & Google TVs (e.g. Philips, Sony)
- Chromecast with Google TV & TVs with _Chromecast built-in_
- Amazon FireTV stick (all generations)
- NVIDIA Shield
- TV boxes running Android (many cheap chinese no-name boxes)
- Xiaomi Mi Box

## SponsorBlock

Electric Eel includes optional SponsorBlock integration. From the [SponsorBlock website](https://sponsor.ajay.app/):

> SponsorBlock is an open-source crowdsourced browser extension and open API for **skipping sponsor segments** in YouTube videos. [...] the extension automatically skips sponsors **it knows about** using a privacy preserving query system. It also supports skipping **other categories**, such as intros, outros and reminders to subscribe [and non-music parts in music videos].

You can select which categories you want to skip in the settings. Unlike the browser addon, in Electric Eel you cannot submit new segments (TVs and TV remotes aren't great devices for such precise operations). Note that SponsorBlock is a free and voluntary project based on user submissions, so don't expect it to 100% work every time. Sometimes, sponsor segments are not yet submitted to the database, sometimes the SponsorBlock servers are offline/overloaded.

## Support

You can report in our Discord group, Telegram group, using `Settings > Debugging > Submit data` in `Electric Eel`, or via [issue tracker on Github](https://github.com/cygnusx-1-org/electriceel/issues) (account required).
