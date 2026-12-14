# Nearby Android

Android demo for the Neighborhood Feed and Product Detail screens of the SE114 Figma design. Open this `android` directory as its own project in Android Studio.

## Run on the emulator

1. Start Docker Desktop. From the `android` directory, build and run the isolated demo backend.

   ```powershell
   docker compose -f demo/compose.yaml up -d --build
   ```

2. Wait until [the health endpoint](http://127.0.0.1:18081/actuator/health) returns `UP`, then load the fixtures and photos into the demo database and MinIO.

   ```powershell
   .\demo\seed.ps1
   ```

3. Start an Android Emulator and run the `app` debug configuration from Android Studio. The included Gradle wrapper can also build the APK with `.\gradlew.bat :app:assembleDebug`. The default debug base URL is `http://10.0.2.2:18081/api/v1/`. For another emulator port, set `nearbyDebugApiUrl` in Gradle properties. For a release deployment, set `nearbyReleaseApiUrl` to the HTTPS API URL.

The guest feed uses a fixed sample center at 10.8700, 106.8000. Search and category filters use the backend query, and tapping a card loads the listing and its public seller profile. The gallery uses image URLs returned by the backend. Login, favorites and transactions are outside this two-screen demo.

The Compose stack uses its own PostgreSQL and MinIO volumes. Stop it with `docker compose -f demo/compose.yaml stop` from this directory. The app's cleartext permission applies to loopback aliases in the debug build.

## Demo photo credits

Fixtures use photos from Wikimedia Commons. Each image retains its original license.

- [Zullo road race bike](https://commons.wikimedia.org/wiki/File:Zullo_road_race_bike.jpg) by André de Saint-Paul, [CC BY 3.0](https://creativecommons.org/licenses/by/3.0/)
- [De’Longhi coffee machine](https://commons.wikimedia.org/wiki/File:De_Longhi_coffee_machine.jpg) by MichalPL, [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/)
- [Mirra chair](https://commons.wikimedia.org/wiki/File:Mirra_Chair_by_Studio_7.5_-_Herman_Miller.jpg) by Luiscarlosrubino, [CC BY-SA 3.0](https://creativecommons.org/licenses/by-sa/3.0/)
- [Monstera V](https://commons.wikimedia.org/wiki/File:Monstera_V.jpg) by Flora Tietze, [CC0 1.0](https://creativecommons.org/publicdomain/zero/1.0/)
