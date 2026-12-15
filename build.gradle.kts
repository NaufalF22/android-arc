// AGP 9 has Kotlin built in, so there is no separate org.jetbrains.kotlin.android plugin.
// The compose/serialization plugin versions below also pick the Kotlin version (AGP aligns to them).
plugins {
    id("com.android.application") version "9.5.3" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.3.0" apply false
    id("org.jetbrains.kotlin.plugin.serialization") version "2.3.0" apply false
}
