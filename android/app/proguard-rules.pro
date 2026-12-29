# ProGuard / R8 rules for LottoAndroid release build
-keep class androidx.sqlite.driver.bundled.** { *; }

# Keep Compose Navigation type-safe @Serializable routes
-keep @kotlinx.serialization.Serializable class com.lotto.app.ui.navigation.** { *; }
