# Stuart Pal

An Android floating companion that can appear over other apps.

## Automatic APK releases

Every push to the `main` or `master` branch starts a GitHub Actions workflow.
The workflow builds the Android **debug APK** and publishes it as an asset in a
new GitHub Release. You can also start the workflow manually from the Actions tab.

After pushing, open the repository's **Actions** tab and wait for
**Build and Release APK** to finish. The APK will then be attached to the new
GitHub Release under the repository's **Releases** page.

### Important

The automatically published APK is a debug-signed APK. It is suitable for
testing and sideloading, but it is not a Play Store production release.
A private release keystore and GitHub secrets would be needed for a
production-signed APK. Never commit a keystore or signing passwords to Git.

## Build requirements

- JDK 17
- Gradle 8.7
- Android Gradle Plugin 8.5.2
- Android SDK platform 34
