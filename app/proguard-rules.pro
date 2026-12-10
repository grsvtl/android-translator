# Правила для R8 (сжатие кода в release).
# ML Kit и Google Play Services приносят свои правила сами (consumer rules),
# поэтому здесь только страховка для классов, которые ищутся по имени.
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_translate.** { *; }
-dontwarn com.google.mlkit.**
-dontwarn com.google.android.gms.**
