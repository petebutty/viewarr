# NewPipe Extractor (YouTube trailers): Rhino runs YouTube's player JavaScript.
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.ClassFileWriter
-dontwarn org.mozilla.javascript.tools.**
-dontwarn javax.script.**
-dontwarn java.beans.**
-dontwarn org.jsoup.**
-dontwarn com.google.re2j.**
-dontwarn jdk.dynalink.**

# A11yTrim (ui/common/A11yTrim.kt): skips Compose's screen-reader work while no screen reader is on (a launcher's
# button-catching accessibility service turned it on for everything). Reflection needs these two names.
-keepclassmembers class androidx.compose.ui.platform.AndroidComposeView { androidx.compose.ui.platform.AndroidComposeViewAccessibilityDelegateCompat composeAccessibilityDelegate; }
-keepclassmembers class androidx.compose.ui.platform.AndroidComposeViewAccessibilityDelegateCompat { java.util.List enabledServices; }

# Hilt finds view models by class name. Two view models a flavour never uses can be merged into one class by R8,
# giving two map entries with the same key and a crash at start. Keep each one its own class.
-keep,allowobfuscation,allowshrinking @dagger.hilt.android.lifecycle.HiltViewModel class *

# mpv: its native code calls MPVLib's methods by name (eventProperty, event, logMessage). Previewarr has its own copy
# of the class (src/launcherMpv), so libmpv's own keep rule doesn't come with it.
-keep class dev.jdtech.mpv.MPVLib { *; }
-keep interface dev.jdtech.mpv.MPVLib$* { *; }
