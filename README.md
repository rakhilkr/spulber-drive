# Spulber Drive

An original Indian bike-combat racer. Six roads, eight riders, solo, two-player and online play.

## Get the APK

**Without a computer:** put the contents of `android/` at the top of a new GitHub repository. Open Actions, run "Build APK", then download `SpulberDrive-apk`.

**With Android Studio:** open the `android/` folder, let it sync, and press Run.

This makes a debug APK for testing. For the Play Store, make a signed bundle in Android Studio (Build > Generate Signed App Bundle).

## Play with friends in the app

- **Same phone:** choose "2 on this phone", lay the phone flat and sit at opposite ends, like chess.
- **Same Wi-Fi or hotspot, no internet needed:** one phone taps Online > Host on this phone, then enters a room code. The others enter the address shown and the same code.
- **Over the internet:** deploy `server/` (FastAPI, with a Heroku Procfile) and enter `wss://your-app.herokuapp.com` as the host address. Run one web dyno with one worker, because rooms are kept in memory.

## Change the game

Edit `src/game.js` (roads are in `REG`, bikes in `BIKES`, rivals in `NAMES`, recorded shouts in `src/voices.js`, shop signs in `sprites()`), run `bash src/build.sh`, then copy `index.html` to `android/app/src/main/assets/`.
