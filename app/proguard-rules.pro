# Keep WireGuard JNI classes if release minification is ever enabled
-keep class com.wireguard.android.backend.** { *; }
-keep class com.wireguard.config.** { *; }
