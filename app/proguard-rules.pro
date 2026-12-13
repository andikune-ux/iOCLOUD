# TDLib uses JNI and dynamically dispatched API objects.
-keep class org.drinkless.tdlib.** { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}
