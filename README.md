# F's Geo Mock — Android Mock Location Provider (Kotlin)

## Overview
F's Geo Mock (`com.fsgeomock.provider`) is a Kotlin / Jetpack Compose Android mock location provider for QA and software testing.
It resolves Google Maps shared links (including short links via HTTP redirect expansion and Share Intent payloads) and broadcasts mock GPS/Fused coordinates from an Android Foreground Service.

## Requirements
- Android Studio Ladybug (2024.2+) or newer
- JDK 17
- Android device or emulator running Android 8.0+ (API 26–35)

## Quick Setup
1. Open the `FsGeoMock-Android` folder in Android Studio and let Gradle sync.
2. Run the `app` configuration on your Android test device.
3. On your phone: Settings -> About phone -> tap **Build number** 7 times.
4. Go to Settings -> System -> Developer options -> **Select mock location app** -> choose **F's Geo Mock**.
5. Grant Location and Notification permissions when prompted.
6. Share any pin from Google Maps directly to **F's Geo Mock**, or paste a Google Maps URL and tap **Resolve Coordinates** -> **Start Mock Location**.

## Legal & Policy Notice
Mock location APIs are provided strictly for software development and testing. Do not use this application to deceive third-party applications, games, or location-verified services.
