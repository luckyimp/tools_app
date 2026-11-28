# Add project specific ProGuard rules here.
# By default, the flags in this file are appended to flags specified
# in the Android SDK build tools.

# ML Kit 条码识别相关规则
-keep class com.google.mlkit.** { *; }
-dontwarn com.google.mlkit.**
