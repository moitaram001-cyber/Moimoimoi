# Build guide
1. Install JDK 21.
2. `./gradlew build` (needs internet: maven.fabricmc.net, maven.meteordev.org, Maven Central, services.gradle.org).
3. JAR: `build/libs/Shinnono-1.21.11.jar` (also `-sources.jar`).
4. CI: `.github/workflows/build.yml` uploads artifact `Shinnono-1.21.11`.

If dependency resolution fails, check `meteor_version` / `loader_version` / Loom version in `gradle.properties` and `build.gradle` against the Meteor addon template for 1.21.11.
