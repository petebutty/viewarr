<p align="center">
  <img src="images/previewarr-banner.png" alt="Previewarr" width="560">
</p>

# Previewarr (preview)

> **This is a preview.** Previewarr tries out the next Viewarr interface. It may change from one release to the next, and parts of it may go or work differently later. **Viewarr carries on as the main app**, and everything here also works in Viewarr, only arranged differently.

Previewarr is built from the same code as Viewarr, with the same live TV, TV guide, players, title pages and libraries. What's new is the way in: a **home screen of tiles and rows**, like an Android TV launcher, in place of Viewarr's side menu, and **one simple Settings page** with the basics only.

It installs **alongside Viewarr** as a separate app, so you can try it without changing anything in Viewarr. You don't need both: either one works on its own.

You can tell them apart by the icon (Previewarr's is orange and pink) and the splash screen, which has a small orange **pre** on it.

## Install

1. On your TV, install the **Downloader** app (by AFTVnews) from the Play Store / Amazon Appstore.
2. In Downloader, enter the code **6733457** (or this link; both always get the newest version):

   `https://github.com/petebutty/previewarr/releases/latest/download/previewarr.apk`

   Allow Downloader to install apps when asked. (Or download `previewarr.apk` from [Previewarr's releases](https://github.com/petebutty/previewarr/releases) and copy it over with **Send Files to TV**, or use `adb install`.)
3. Open **Previewarr** from your apps. On Google TV it may be under *Apps → See all*.

Previewarr's downloads have their own page, [petebutty/previewarr](https://github.com/petebutty/previewarr/releases): `previewarr.apk` (always the latest) and `previewarr-<version>.apk` (that version). Viewarr's are on [Viewarr's releases](https://github.com/petebutty/viewarr/releases). The code and these guides are shared, here.

## Setup

Setup is the same as Viewarr's: the same accounts and sources (Dispatcharr or an IPTV login, Plex, Jellyfin / Emby, Trakt, addons, TMDB and the rest), the same setup on your phone with a QR code, and the same optional [Viewarr plugin](LIVE-TV.md#viewarr-plugin-optional) on your Dispatcharr server. Follow the **[setup guide](SETUP.md)**.

Previewarr is a separate app, so it keeps its own sign-ins and settings on the TV: setting it up doesn't change Viewarr, and the other way round.

## The home screen

Previewarr opens on its home screen. From the top:

- **Search**, **Settings (⚙)** and the clock, top right.
- The highlighted title's **name, details and story**, with its artwork faded in behind them in the top-right corner. Stay on a title for a moment and its **trailer** plays there (turn trailers on or off in **Settings → Playback → Trailers**).
- **A row of tiles** (see below).
- **Rows of films and shows**: **Continue watching**, **Recently added**, **Upcoming episodes**, then a row for each of your streaming services.

Cards are wide (16:9), with the title written over the picture, and a bar showing how far through you are on anything part-watched. A soft glow turns round the card you've highlighted.

### The tiles

The tiles open the main parts of the app:

| Tile | What it opens |
|---|---|
| **Now playing** | Only while something is playing in the corner: back to full screen. |
| **Live TV** | The TV guide. |
| **Discover Movies** | Films to watch next: trending, new on the streaming services, in cinemas, popular and top rated, your watchlist and what's recommended for you. Nothing from your own libraries: those are the Library tile and any library you pin. |
| **Discover Shows** | The same for shows, with what's on TV this week. |
| **Requests** | Once Seerr is set up: everything that's been requested, as a list to follow and manage. Each line shows where it stands (downloading with its progress and time left, waiting for a release, waiting for approval, available), who asked, when, and 1080p or 4K. The left side narrows the list to one state. OK on a request opens its title page or cancels it, and approves or declines one that's waiting (with Seerr's API key). Download progress needs **Enable Scan** switched on for Radarr and Sonarr in Seerr's settings, or Radarr and Sonarr connected directly. For the server's owner: connect **Radarr** and **Sonarr** in Settings → Sign-ins (address and API key) and the page also lists every download as they have it, including ones nobody requested, says what's stuck and why, and adds **Search again**, **Remove download** and **Remove and find another release**. |
| **Library** | Every library on your servers, each as a tile. See [Library](#library). |
| **Music** | Your music (when it's set up). |
| **Sports** | The fixtures for your teams and leagues, and the channel showing each (the football pitch tile). |
| **Streaming services** | Netflix, Disney+, BBC iPlayer and the rest, each with its own logo: new, originals, popular and top rated on that service. These come from your addons' rows. |
| **All apps** | Every app on the box (0.33.0 and later): OK opens one, hold OK for more. |
| **YouTube (native)** | YouTube inside Previewarr, once the Viewarr Tube plugin is installed (0.33.0 and later). See [YouTube](#youtube). |
| **Pinned libraries** | Libraries you've pinned from the Library page (see [Library](#library)): **OK** goes straight into that library, **Back** comes home. |

On a Discover page, **Lists** (beside the page's name; Up from the first row) adds more rows, each on or off: Trakt's charts (most anticipated, most watched this week, box office), a row for any genre you tick, and curated lists from Trakt and MDBList such as IMDb's top 250. Nothing needs setting up. **Add a list…** there adds any public Trakt or MDBList list as a row: pick from Trakt's popular or trending lists, search them, or give a list's address. Any row can be moved or hidden: Left from its first poster.

Live TV and Sports need live TV to be set up.

### Moving and hiding tiles

**Hold OK** on a tile:

- **Move**: press **Left / Right** to move it along the row, then **OK** to put it down.
- **Hide**: takes it off the home screen. (On a pinned library it's **Unpin**.)

Hidden tiles come back in **Settings → Home screen tiles**, where OK switches each one on or off.

**Folders** (0.32.1 and later): hold OK on a tile → **Add to folder…** puts it in a folder (a new one, or one you've made), so services you rarely use share one tile. OK on a folder opens it; hold OK on it to move, rename or remove it (its tiles go back on the row).

### The rows

- **Continue watching**: the episode you're part way through or the next one, one card a show, newest first (see [Films & shows](FILMS-AND-SHOWS.md#continue-watching)). Hold OK on a card for **Remove from Continue watching** or **Drop show**.
- **Recently added**: what's new on your servers.
- **Upcoming episodes**: episodes on their way for your shows.
- A row shows only when it has something in it.
- **App channels** (0.32.1 and later): rows other apps offer for TV home screens (SmartTube's Subscriptions, Plex, YouTube and others). Switch each on in **Customise → Home screen → App channels**; Android asks once whether Previewarr may see them. OK on a card opens it in that app.
- **A row for each streaming service**: press **Left** on its first title and the service's own tile slides in at the start of the row, so you know which service it is; OK on it opens the service.

**OK** on a card opens its title page, the same as in Viewarr. **Back** from the title page comes home.

### Getting around the home screen

- **Back** in the middle of a row goes to the start of that row.
- **Back** at the start of a row goes up to the top of the home screen.
- **Back** on the first tile: *Press Back again to exit*.
- There's no side menu. **Left** at the edge of a row does nothing; use **Back** to get home.

Coming back home lands you on the card you left from.

## Films and shows: the mini player

- **Back** while a film or episode plays full screen: it carries on in the **mini player**, in the top-left corner, while you browse.
- The **Now playing** tile (first on the home screen) brings it back full screen.
- **Hold Back** stops it.

Everything else about films and shows (title pages, Play and sources, players, subtitles, Trakt) works as in Viewarr: see [Films & shows](FILMS-AND-SHOWS.md).

## Live TV

- The **Live TV** tile opens the **TV guide**. **OK** on a channel plays it in the guide's window, and full screen.
- **Back** from full screen goes back to the guide.
- **Back** in the guide, with a channel playing, goes back to it full screen. With nothing playing, Back goes home.
- **Hold Back** in the guide goes home, and the channel **keeps playing in the corner** of the home screen, with a **Now playing** tile to bring it back full screen. (Settings → Remote buttons → Hold Back → In the TV guide; whatever you set, there's always a button that goes home.)
- Open another page (Movies, a title, Sports…) and the channel keeps playing in that page's corner.
- **Hold Back** on full screen, on the home screen or on those pages stops it.
- Starting a film stops the channel, so there's only ever one picture in the corner.

Going to the TV's home screen or into standby lets the channel go, and it picks up again when you come back.

**Opening straight into live TV:** **Settings → Live TV → App opens on**: **Home screen** (as standard), **TV guide**, or **Last channel, full screen**. It applies each time you open Previewarr; Back still comes to the home screen. **Live TV opens** (same page) does the same for the home screen's **Live TV** tile: the **TV guide** (as standard) or **Last channel, full screen**.

**Colours:** **Settings → Appearance → Live TV**: **Background colour** and **Highlight colour** (used everywhere) and **Selection colour** (the guide's highlighted programme and channel: the highlight, soft white or a colour of its own). The same three, and the same list, as Viewarr. The lists stay open while you try colours; **Back** closes them.

**The info bar's glass:** the **Transparency** button on the live TV info bar has **Info bar & pop-ups** (how see-through it is) and **Glass colour** (a tint for the info bar, the channel list and pop-ups).

The guide, catch-up, recordings, reminders, the info bar, source switching (including **[Make this the best stream](LIVE-TV.md#make-this-the-best-stream)**) and everything else about live TV work as in Viewarr: see [Live TV](LIVE-TV.md).

## Sports

The **Sports** tile opens the Sports page: your teams' and leagues' games and the channel showing each. Choose your teams in **Settings → Sports**. See [Live TV → Sports](LIVE-TV.md#sports).

## Library

The **Library** tile lists every library on your Plex, Jellyfin and Emby servers and your IPTV films and series, each as a wide tile. A tile's colours, symbol and badge come from the library's name ("Anime", "Kids", "4K", "Documentaries", "Subs"…), with a picture from the library behind and how many titles it has.

- **OK** on a tile opens the library: every title, to the end. **View: Details** (as standard) shows four posters across with a panel beside them for the highlighted title: its picture and logo, year, length, seasons, genres, what's left to watch and the summary. **View: Wall** fills the screen with posters.
- **Across the top**: **Sort**, then everything that server can filter by (Unwatched, Genre, Year, Age rating, Resolution…). An on / off one switches with OK; the others open a list. The ones in force are lit and say what's picked, the count follows, and **Clear filters** puts them all off. A library remembers its sort and filters.
- **The A–Z strip** down the right (Right from the last poster in a row): Up / Down through the letters and the wall follows; OK or Left goes to that letter's first title.
- **OK** on a poster opens its page; **Back** from it returns to the same poster. **Back** on the wall returns to the libraries.
- **Hold OK** on a library's tile → **Hide this library**. Hidden ones sit at the foot of the page; OK on one brings it back.
- **Hold OK** on a library's tile → **Pin to home screen**: it joins the home screen's tiles, after the streaming services. **Unpin from home screen** takes it off again.

Some Jellyfin-style servers answer with their own folders (Titles, Genres, Years, Actors…) instead of a library's titles. There the wall opens on the titles, and the server's folders are the buttons across the top, one at a time.

## Recordings

The **Recordings** tile opens what you've recorded, what's recording now, what's scheduled and your series recordings, as rows of cards. **Back** goes to the start of the row, then to the top, then home.

## Voice

The remote's **mic** button (or the mic at the top right of the home screen) shows a small **Listening…** bar at the foot of whatever is on screen, with your words as you say them. Say a channel's name to tune to it; anything else is searched for. **Back** cancels. If Android asks which app should answer the mic button, pick Previewarr and **Always**.

## Settings

**⚙** on the home screen opens Settings: one page, with the list on the left and what the highlighted entry covers beside it. **OK** opens an entry, **Back** comes back to the list, and **Back** again goes home.

It's grouped as Viewarr's Settings, with the basics only:

| Group | Entries |
|---|---|
| **Find** | **Search settings**: find any setting by name. |
| **Accounts** | **Accounts & sources**: your live TV, Plex, Jellyfin, Emby, Trakt, addons and music sign-ins. |
| **Look & controls** | **Appearance**, **Home screen tiles**, **Remote buttons**, **Notifications**. |
| **Watching** | **Live TV**, **Playback**, **Sports**, **Watchlist**. |
| **Live TV server** | **Dispatcharr plugins** (admins only), **Refresh channels & guide**. |
| **This TV** | **Troubleshooting**, **Advanced**, **Home Assistant**, **About**, **Sign out of everything**. |

Kept from Viewarr: the TV guide's look, the info bars, **Auto-play match** rules, Live TV, Playback, subtitles, audio and video, the watchlist, Sports, Home Assistant, plugins, notifications, Remote buttons, Advanced, Troubleshooting and About. Each page works as described in [Settings](SETTINGS.md).

Left out, because Previewarr has one look of its own: themes, wallpapers and colours (except the TV guide's own colours), the main menu, the news ticker, browsing styles, poster options (rows are always wide), title-page parts and the order of ratings. Settings you can't see keep their defaults.

With a film or channel in the corner, Settings moves it over to the top right and you can see the settings through it. **Hold Back** on Settings stops it.

New in 0.32.1, under **Settings → Home screen**:

- **Screensaver**: the home screen's wallpaper pictures full screen with the clock and the weather, after 5 to 60 minutes with nothing pressed and nothing playing. **Box screensaver** makes it the box's own screensaver too.
- **Safety lock**: a 4-digit PIN asked for before Settings, the Customise panels or changing the home screen, so children can't change things by accident. Watching is never locked.
- **Quick settings**: the sliders button at the top right of the home screen opens a widget of live tiles under it, on the home screen itself: the network and the box's address, remotes and headphones connected, the display, storage and memory, as they are now. What an app may change is changed right there: a **Sleep timer** (OK steps through 15 to 120 minutes; playback stops, and with Previewarr as the launcher the box goes to sleep), **Memory** (OK closes background apps), **Screensaver** (start it now), **Restart Previewarr** (closes the app and opens it again, for when something's stuck), **Restart box** (with Use as launcher on: opens the box's own power menu, where Restart is) and, on a TV, **Source** (its HDMI and other inputs). Choosing a Wi-Fi network, pairing a remote and the resolution belong to Android: OK on those tiles opens that one Android page, and Back comes back. Back, or Up off the widget, closes it. (0.32.1 had a list of shortcuts here.)

New in 0.33.0:

- **Use as launcher** (Settings → Home screen): with it on, the remote's Home button opens Previewarr, and Previewarr also opens when the box starts and whenever the box's own launcher would show (an app closed with Back, after an update). If Android switches it off, which it can after some updates, the **(i)** button on the home screen says so, with **Switch it back on**.
- **All apps** tile: every app on the box, with the ones you opened from Previewarr most recently in a row at the top. **OK** opens one; **hold OK** to put it on the home screen or take it off, open its page in Android's settings, or uninstall it (apps you installed).

## Plugins

New in 0.33.0. Some parts of Previewarr come as **plugins**: small extra packages you add only if you want them, so the app itself stays small (about 11 MB, down from 55 MB). They're found and installed from inside Previewarr, in **Settings → System → Plugins → Install plugins**:

| Plugin | What it adds |
|---|---|
| **Viewarr Tube** | Native YouTube: your YouTube home, subscriptions, history and playlists, played in Previewarr's own player. See [YouTube](#youtube). |
| **Viewarr mpv** | The mpv player, as a second player next to the built-in one. Without it everything plays in the built-in player, and the mpv choice and **Switch to mpv** don't show. |
| **Viewarr Radio** | Internet radio: a **Radio** tile on the home screen with stations from around the world. See [Radio](#radio). |

Each plugin has one row that says whether it's installed. **OK** installs it, or updates it when there's a newer one; **hold OK** on an installed plugin for **Look for an update** and **Remove**. Android asks you to confirm each install, once Previewarr is allowed to install apps (Android asks the first time).

Previewarr looks for plugin updates by itself. When one is out, a banner says so and a **download button** appears by the clock on the home screen: it opens Install plugins directly. A plugin with settings of its own (Viewarr Tube) has a tile for them under **Settings → System → Plugins**.

Plugins come from Previewarr's own GitHub releases and must be signed with the same key as Previewarr; anything else is refused. They have no icon of their own and don't open by themselves.

If you used mpv in 0.32.x: after updating, install **Viewarr mpv** from Settings → System → Plugins → Install plugins and your mpv settings carry on as they were.

## YouTube

New in 0.33.0, with the **Viewarr Tube** plugin installed: the **YouTube (native)** tile opens YouTube inside Previewarr. (The plain **YouTube** tile is the YouTube app, if it's on the box.)

- **Sign in** with the code shown, on your phone or computer, to see your own Home, Subscriptions, History and Playlists. Without signing in you can still search.
- **Channels**: your subscribed channels, with a search box to find any YouTube channel.
- **Search**: Previewarr's own search shows YouTube results too, and **More on YouTube** opens them here.
- Videos play in Previewarr's own player, with its info bar and remote buttons.
- The info bar has a **Resolution** button for the video's sizes, and **Audio** shows only your audio language (Settings → Playback → Audio language), the original and the one playing, not every dubbed language.
- Down on the info bar: **YouTube: recommended** and **YouTube: more from the channel** rows, only while a YouTube video is playing. Switch either off in the info bar's rows settings.
- **Skipping** (SponsorBlock): sponsors, self-promotion and "like and subscribe" reminders are skipped by themselves; intros, outros, previews, filler and off-topic music parts get a skip button. Each one can be **Skip by itself**, **Button** or **Off** in **Settings → System → Plugins → Viewarr Tube**, where the start **Resolution** is too. The parts show on the seek bar in their own colours.
- **TV home rows**: Viewarr Tube offers Home, Subscriptions, History and Playlists as rows; switch them on in **Customise → Home screen → App channels** (off until you do).

Viewarr Tube is built on the open-source libraries behind SmartTube (MIT licence). Like SmartTube, it talks to YouTube the way YouTube's own TV app does, which YouTube doesn't officially allow: it's your choice to install it.

## Radio

New in 0.33.0, with the **Viewarr Radio** plugin installed: the **Radio** tile opens internet radio, from the free [Radio Browser](https://www.radio-browser.info) community directory. No account is needed.

- **Rows**: your favourites, popular stations in your country and around the world, genres and countries. A search box finds a station by name.
- **OK** plays a station. It plays like music: the small now-playing bar shows it, and it carries on while you browse. OK on the station that's playing opens the player screen.
- **Hold OK** on a station: add it to your favourites, or take it out. Favourites are kept on this TV.
- **Hold Back** stops the station, wherever you are.

## The remote

Previewarr starts with Viewarr's **Classic** buttons: Up / Down change channel on live TV, OK opens the controls, and so on. Each button can still be changed in **Settings → Remote buttons**. See [Remote control](REMOTE.md).

Where a button in Viewarr would open the side menu, in Previewarr it doesn't: **Back** is the way home. The guide's channel groups still open as in Viewarr.

## Links from outside

Previewarr has its own link name, `viewarrl://`, so links reach the right app when both are installed. The commands are the same as Viewarr's `viewarr://` links: see [Controlling Viewarr from outside](AUTOMATION.md).

## What's different from Viewarr

| | Viewarr | Previewarr |
|---|---|---|
| **The way in** | The glass side menu | A home screen of tiles and rows |
| **Settings** | Every option, with Customise and Advanced pages | One page, the basics only |
| **Look** | Themes, wallpapers, glass, browsing styles | One dark look with an orange highlight |
| **Remote preset** | Viewarr buttons, or Classic | Classic (each button changeable) |
| **Rows** | Posters or wide cards | Always wide cards |
| **Live TV tile / entry** | Live TV in the menu | The TV guide |

Everything else is the same: live TV and the guide, recordings, sports, films and shows, [Music](MUSIC.md), [Home Assistant](HOME-ASSISTANT.md), [Profiles](PROFILES.md) and [Privacy](PRIVACY.md).

## Troubleshooting

**I installed the wrong app**
Check the file name: `previewarr.apk` is Previewarr, `viewarr.apk` is Viewarr. They install side by side, so installing one never replaces the other.

**A tile has gone from the home screen**
It may be hidden: switch it back on in **Settings → Home screen tiles**. Music shows only once music is set up, and Live TV and Sports only with live TV. Streaming service tiles appear once your addons' rows have loaded.

**I can't find a setting I use in Viewarr**
Try **Search settings**. Some of Viewarr's options aren't in Previewarr (see [Settings](#settings)); for those, use Viewarr.

**The old icon still shows on the TV's home screen**
Some launchers keep the old picture. See [Setup → Troubleshooting](SETUP.md#5-troubleshooting).

For channels, playback or a slow box, see [Troubleshooting](TROUBLESHOOTING.md). Found something odd in the preview? Please say so in [Issues](https://github.com/petebutty/viewarr/issues), and mention it's Previewarr.
