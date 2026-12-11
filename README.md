<div align="center">

<img src="docs/icon.png" width="128" alt="Lumen">

# Lumen

### A clean, ad-free home screen for the Amazon Fire TV Stick. No root.

Your apps, a photo and the time. Nothing else.
Plus one command that turns off Amazon's ads, tracking and background bloat.

<img src="docs/home.jpg" alt="Lumen, a minimal custom home screen on an Amazon Fire TV Stick" width="100%">

</div>

| Amazon's home screen | Lumen |
| --- | --- |
| ![Stock Fire TV home screen with a sports betting ad and autoplaying trailers](docs/before.jpg) | ![Lumen home screen with a glass dock of apps](docs/home.jpg) |

The stock Fire TV home screen above was captured on the stick Lumen was built on. It had a sportsbook ad in the middle of it.

## What you get

- **A home screen that's just your apps.** A photo, weather, the time and date, and a row of app tiles on a subtle dark backdrop. The focused app grows; app names remain in the drawer.
- **The Home button opens Lumen,** not Amazon's screen. It also opens after a restart.
- **An app drawer** with everything installed. Hold OK on any app to put it on the dock, move it or take it off.
- **Wallpapers.** Fifteen dark gradients, a Marquee pattern, or your own photo.
- **A debloat script** that turns off Amazon's ads, screen tracking, telemetry, shopping, Alexa and Prime Video if you want. Every change is undoable.
- **Updates itself** from this repo's releases. One OK on the remote, no computer needed.
- **Small and fast.** A 2 MB app in plain Java with no libraries, made for a stick with 1 GB of RAM.

## Screenshots

All taken on a Fire TV Stick HD.

| App drawer | Moving an app on the dock |
| --- | --- |
| ![Lumen app drawer listing every installed Fire TV app](docs/drawer.jpg) | ![Lumen dock menu with Move left, Move right and Remove from Home](docs/menu.jpg) |

The original twelve dark gradients:

![The twelve Lumen wallpapers: dark gradients in arctic teal, aubergine, dusk, eclipse, ember, emerald, forest, graphite, midnight, nebula, ocean and royal blue](docs/wallpapers.jpg)

Three glow options add contrast while keeping the clock and weather corners dark:

<img src="app/assets/wallpapers/ocean-glow.jpg" width="32%" alt="Ocean glow wallpaper"> <img src="app/assets/wallpapers/royal-glow.jpg" width="32%" alt="Royal glow wallpaper"> <img src="app/assets/wallpapers/ember-glow.jpg" width="32%" alt="Ember glow wallpaper">

## Results on a Fire TV Stick HD

Measured on a Fire TV Stick HD (AFTSS), Fire OS 7.7.1.4, which has 900 MB of usable memory.

| | Before | After |
| --- | --- | --- |
| Free memory, idle on the home screen | 222 MB | 284 MB, with YouTube playing |
| Amazon's home screen in memory | 140 MB | 34 MB, sitting in the background |
| Prime Video in memory, never opened | 192 MB | off |
| Alexa in memory | 95 MB | off (optional) |
| Apps Amazon wakes up in the background | Tubi, Fubo, Netflix | none |
| Ads on the home screen | sports betting, trailers | none |

## Will it work on my Fire TV?

| Device | Fire OS | Works? |
| --- | --- | --- |
| Fire TV Stick HD, Lite, 3rd gen, 4K (1st gen), 4K Max (1st gen), Cube | Fire OS 7 | Yes. Tested on Fire TV Stick HD, Fire OS 7.7.1.4, and reported working on 4K Max (1st gen), Fire OS 7.7.1.3, and on an Insignia Fire TV Edition TV, Fire OS 7.7.1.7. |
| Fire TV Stick 4K (1st gen) and others not yet on Fire OS 7 | Fire OS 6 | Yes, with the differences below. Tested on Fire TV Stick 4K (1st gen), Fire OS 6.7.1.1. |
| Fire TV Stick 4K (2nd gen), 4K Max (2nd gen), newer Cubes | Fire OS 8 | Should work. Not tested yet, reports welcome. |
| Fire TV Stick 4K Select and other Vega OS devices | Vega OS | No. Vega OS can't install Android apps. |
| Android TV, Google TV, Chromecast with Google TV | Android | Yes, as a normal launcher. Pick it as the default home screen. |

Not sure which you have? Settings > My Fire TV > About shows the device and its Fire OS version.

## Install it with Claude Code

The easy way. [Claude Code](https://claude.com/claude-code) does the setup, and you press OK on the remote when the TV asks.

**1. Turn on developer mode on the Fire TV.**
Settings > My Fire TV > About. Highlight the device name and press OK 7 times. Go back, open Developer Options and turn on **ADB debugging**. Your Fire TV's IP address is under Settings > My Fire TV > About > Network.

**2. Open Claude Code on a computer on the same Wi-Fi.** Then paste this:

```text
Install Lumen on my Fire TV: https://github.com/ssandeep104/Lumen
My Fire TV's IP address is <ip address>. It's a <model, from Settings > My Fire TV > About>.

1. Clone the repo. Read README.md, scripts/lumen.sh and debloat.txt before running anything.
2. Install what's missing to build it (Java 17, Android SDK, adb), as scripts/build.sh describes.
3. Run ./scripts/lumen.sh install <ip>. Tell me when to accept the debugging prompt on the TV.
4. Run ./scripts/lumen.sh debloat <ip> --dry-run and explain each group in debloat.txt in plain
   words. Ask me which groups I want before turning anything off.
5. Run ./scripts/lumen.sh debloat <ip> with the groups I chose, then restart the TV and show me
   free memory before and after.
6. Check that pressing Home opens Lumen, and tell me how to undo everything.
```

## Install it by hand

You need `adb` and, to build it yourself, Java 17 and the Android SDK. On a Mac:

```sh
brew install --cask android-platform-tools android-commandlinetools
brew install openjdk@17
sdkmanager "platforms;android-34" "build-tools;34.0.0"
```

Then:

```sh
git clone https://github.com/ssandeep104/Lumen.git
cd Lumen
./scripts/lumen.sh install 192.168.1.50        # your Fire TV's IP address
```

The first time, the TV asks to allow debugging from your computer. Pick "Always allow" and press OK.

**Moving from FireFrame:** Lumen uses the new Android package `com.lumen.home`. Android installs it as a separate app; the installer disables the old `com.fireframe.home` launcher so the two Home services do not compete. The old app and its data stay on the TV for rollback, but Android does not transfer its dock or private wallpaper choice to Lumen. Set those again in Lumen after installation. The existing Supabase wallpaper bucket remains connected.

To rebuild and update an already configured Fire TV, run:

```sh
./scripts/build-and-install.sh
```

It builds a fresh APK, installs it, turns on the Home button service, and checks that Home opens Lumen. It uses the saved Firestick address or the only connected ADB device. You can pass an address such as `192.168.1.50:5555` to choose the device. The build uses the configured `lumen.keystore` Git setting or the `KEYSTORE` environment variable so updates use the same signing key as the installed app. Existing `fireframe.keystore` and `fireframe.device` Git settings remain supported during migration.

Prefer not to build? Download the APK from [Releases](https://github.com/ssandeep104/Lumen/releases/latest), copy it to `out/lumen.apk` in your clone, and run `./scripts/lumen.sh install <ip>`. The script installs it and turns on the Home button service.

## Debloat

```sh
./scripts/lumen.sh debloat 192.168.1.50 --dry-run          # see what would change
./scripts/lumen.sh debloat 192.168.1.50                    # ads, tracking and junk
./scripts/lumen.sh debloat 192.168.1.50 --also alexa,primevideo,livetv
./scripts/lumen.sh debloat 192.168.1.50 --all              # every group
```

Apps are disabled, not deleted. [debloat.txt](debloat.txt) lists every package with a note on what it is.

| Group | What turns off | What you lose |
| --- | --- | --- |
| `safe` (always) | ads, automatic content recognition, recommendations, shopping, News, telemetry, demo mode, tutorials, Amazon Kids, Luna, Wi-Fi password sync, coral reef and jellyfish screensaver apps that ship a proxy SDK | nothing you'd use |
| `alexa` | Alexa and its media, calling and multi-room audio services | voice search on the mic button |
| `primevideo` | Prime Video | Prime Video |
| `livetv` | Amazon's Live TV guide | the guide. Channel apps like Tubi and Fubo still work on their own. |
| `amazonapps` | Amazon Music, Amazon Photos, Silk Browser | those apps |
| `casting` | Fire TV's screen mirroring and Amazon's cast receiver | mirroring a phone or PC. Casting from the Netflix and YouTube apps keeps working. |
| `updates` | Amazon's forced updater | forced updates. Regular updates are protected and stay on. |

Fire OS protects some packages, like crash reporting and the main metrics service. The script says "Fire OS refused" for those and moves on. Restart the TV afterwards to free the memory.

## How the Home button works

Fire OS won't let you change the home screen, and it refuses to disable, uninstall, hide or suspend Amazon's launcher without root. I tried all four.

So Lumen works around it. A small accessibility service keeps a hidden, ready-to-show copy of the home screen in an overlay window. It covers Amazon's launcher the instant that launcher starts to open, before it paints. Two signals trigger it: Amazon's own launcher sends an unguarded `com.amazon.tv.launcher.HOME_PRESSED` broadcast that Lumen listens for, which lands about half a second sooner than the accessibility window event that acts as the backup. Behind the overlay, Lumen opens as a normal app, which Fire OS holds back for 5 seconds after Home, and once it has drawn its first frame the overlay steps aside. It's the same screen, so you can't see the handoff.

If you pick an app in those 5 seconds, Lumen can't start it directly (Fire OS holds it), so it presses that app's tile on Amazon's launcher behind the overlay instead. Amazon's own launches aren't held, so the app opens right away. At boot, Lumen opens itself as soon as the TV has started.

This reliably keeps Amazon's home screen off the screen in testing, but it's a reaction, not a block: on a slow frame you might catch a flicker. The only way to remove Amazon's launcher outright is root, which this project does not do.

### On Fire OS 6

Fire OS 6 never starts a third-party accessibility service, and keeps Home's broadcasts to Amazon's own apps. So there Lumen watches the system log instead (`scripts/lumen.sh install` grants it `READ_LOGS` and the overlay permission): Amazon's launcher coming to the front, and the new intent it gets on every Home press. It covers it with the same overlay and opens Lumen behind it.

Two differences from Fire OS 7:
- An app picked on the overlay in the 5 seconds after Home opens when those 5 seconds are up, since pressing Amazon's tiles needs the accessibility service.
- Back on Amazon's home screen brings Lumen back. Many TV remotes, which reach the stick over HDMI-CEC, keep Home for the TV and never pass it on, so Back is the way out of Amazon's home screen there.

Amazon's launcher still runs in the background, using about 35 MB instead of 140 MB. To get to it, open Settings on Lumen's top right and pick "Amazon home screen".

## Home button

On Fire OS 7 and 8, Lumen takes the Home button through its accessibility service, **Lumen Home button** (`com.lumen.home/.HomeService`). Fire OS won't let a third-party launcher be the default home screen, so Lumen can't just register as Home. Instead, the service notices when Amazon's launcher opens and covers it with Lumen, as described above. If the service is off, Home goes to Amazon's home screen.

Every install path turns it on: `./scripts/lumen.sh install <ip>`, `./scripts/build-and-install.sh` and `./scripts/add-wallpaper.sh`. They add Lumen to the enabled accessibility services without removing any others, and they can be run again safely. They also grant Lumen `WRITE_SECURE_SETTINGS`, so Lumen puts the service back by itself if it ever gets switched off.

To turn it on by hand, once, from a computer with adb:

```sh
adb connect 192.168.0.110:5555
adb shell settings get secure enabled_accessibility_services
```

If that prints nothing or `null`:

```sh
adb shell settings put secure enabled_accessibility_services com.lumen.home/com.lumen.home.HomeService
```

If it lists other services, add Lumen after them with a colon instead, for example `other.pkg/other.pkg.Service:com.lumen.home/com.lumen.home.HomeService`. Then:

```sh
adb shell settings put secure accessibility_enabled 1
adb shell pm grant com.lumen.home android.permission.WRITE_SECURE_SETTINGS
```

To check it:

```sh
adb shell settings get secure enabled_accessibility_services
adb shell dumpsys accessibility | grep -i lumen
adb shell input keyevent KEYCODE_HOME
```

The first command should list `com.lumen.home/com.lumen.home.HomeService`, and the second should show Lumen's service as bound. After the third, Lumen should be on screen. `./scripts/lumen.sh undo <ip>` turns the service off again.

## More wallpapers without a rebuild

Upload a JPEG, PNG or WebP (5 MB at most) to the `wallpapers/` folder of the `fireframe` bucket in Supabase Storage. Within 15 minutes of the home screen coming up, Lumen downloads it and adds it to the picture button's cycle, after your own photo and before the built-in ones. The caption is the file name: `blue-hour.jpg` shows as "Blue Hour". Replacing a file updates it on the TV, deleting it removes it, and a file named like a built-in one (`midnight.jpg`) takes its place. Downloaded wallpapers stay on the TV, so they still work offline.

## Your own wallpaper

To bundle a wallpaper in the APK, drop the image into `app/assets/wallpapers`, then run this from the project folder:

```sh
./scripts/add-wallpaper.sh "My Wallpaper.png"
```

The script registers a picker entry, prepares a JPEG, builds `out/lumen.apk`, and installs and selects the wallpaper on your Fire TV. The TV screenshot is saved in `screenshots/`. Source images keep their appearance. A filename that maps to an existing picker entry updates that entry. Before any JPEG is overwritten, its previous image is saved in `wallpaper-originals/`.

The script uses the only connected ADB device, or the address saved with `git config --local lumen.device IP:5555`. Use the same signing key as the installed APK. Set `KEYSTORE` or save its path with `git config --local lumen.keystore /path/to/key.jks`. Use `./scripts/add-wallpaper.sh --build-only "My Wallpaper.png"` to stop after building.

To preview a photo on the TV without bundling it:

```sh
./scripts/lumen.sh wallpaper 192.168.1.50 ~/Pictures/beach.jpg
```

The photo is resized to 1080p and becomes the wallpaper. The picture button on Lumen cycles through it and the built-in ones.

## Capture the TV screen

```sh
./scripts/screenshot.sh
```

This saves the current Fire TV screen as a PNG in `screenshots/` without opening or navigating the launcher. Names use your Mac's local time in day-month-year order, for example `lumen-27-11-2026_07-12-30.png`. The script uses the saved Firestick address or the only connected ADB device. Pass an address such as `192.168.1.50:5555` to choose a device explicitly.

## Updating

Lumen checks this repo for a new release once a day. When there is one, it tells you on the home screen, and **Update to Lumen x.y.z** shows up in Settings at the top right. Pick it, then choose Install when the TV asks. Amazon's home screen shows for a couple of seconds while Android swaps the app, then Lumen comes back on its own with your dock, wallpaper and Home button as they were.

Fire OS asks for that one OK on every app install outside Amazon's Appstore, so updates can't be fully silent without root.

For an older installation without the updater, update by hand:

```sh
git pull
./scripts/lumen.sh install 192.168.1.50
```

## Undo

```sh
./scripts/lumen.sh undo 192.168.1.50               # turn every app back on, give Home back to Amazon
./scripts/lumen.sh undo 192.168.1.50 --uninstall   # and remove Lumen
```

The list of what was turned off is saved on the TV as well as in this folder, so undo works from any computer. When you're done, turn ADB debugging off in Developer Options.

## Using it

| Remote | Does |
| --- | --- |
| Left, Right | move along the dock |
| Up | reach the wallpaper, apps and settings buttons |
| OK | open an app |
| Hold OK, or press Menu (☰) | move an app, take it off the dock, or add one from the app drawer |
| Back | close a menu or the app drawer |

## FAQ

**Can I change the Fire TV launcher without root?**
Not officially. Since 2023 Fire OS ignores the default home setting and blocks disabling Amazon's launcher. Lumen gets the same result with an accessibility overlay, explained above.

**How do I remove ads from the Fire TV home screen?**
Replace the home screen. Ads live in Amazon's launcher, so with Lumen in front you don't see them. `./scripts/lumen.sh debloat` also turns off the ad services themselves.

**Why is my Fire TV Stick so slow?**
Memory. A Fire TV Stick HD has under 1 GB, and out of the box Amazon keeps Prime Video, Alexa, a recommendation service and a content tracker loaded, and wakes streaming apps in the background for the Live tab. On the test stick that took free memory down to about 220 MB.

**Is it safe?**
It only disables apps, never deletes them, and it never touches the launcher, Settings, the remote, Bluetooth, the Appstore or sign-in. Everything is undoable. It's still your device and your call. If something goes wrong and `undo` can't reach the TV, a factory reset (hold Back and Right on the remote for 10 seconds) puts it back to stock.

**Does voice search still work?**
Yes, unless you turn off the `alexa` group.

**Will an Amazon update break it?**
It could. If Home stops opening Lumen after an update, run `./scripts/lumen.sh install <tv-ip>` again. Open an issue with your Fire OS version if that doesn't fix it.

## Inside

| File | What it is |
| --- | --- |
| `app/src/.../HomeScreen.java` | the whole home screen, one view in plain Java |
| `app/src/.../HomeService.java` | the Home button: overlay plus redirect |
| `app/src/.../MainActivity.java` | Lumen as an app, and the boot receiver |
| `app/src/.../Updater.java` | checks GitHub releases and installs updates |
| `scripts/build.sh` | builds the APK with the SDK's own tools, no Gradle, in about ten seconds |
| `scripts/build-and-install.sh` | builds, updates, and verifies an existing Fire TV installation |
| `scripts/lumen.sh` | install, debloat, wallpaper, memory and undo |
| `scripts/add-wallpaper.sh` | bundles a wallpaper and builds and installs the APK |
| `scripts/screenshot.sh` | saves a timestamped capture of the TV screen |
| `debloat.txt` | every package the debloat can turn off, with notes |

## Credits

Lumen borrows ideas from two projects. [CleanFrame](https://github.com/nthnclrk/CleanFrame) by @nthnclrk did the look, a photo with a glass dock, for Samsung's The Frame. [TV Detox](https://github.com/Ansub/tv-detox) by @Ansub did an agent-run cleanup for Android TV, and Lumen's build script follows its approach.

Fonts, icons and photos keep their own licenses, listed in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md). Lumen isn't affiliated with Amazon or any streaming service.

MIT licensed. See [LICENSE](LICENSE).
