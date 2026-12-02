-keep class dev.quang36.laucherrust.bridge.** { *; }
-keepclasseswithmembers class * {
    native <methods>;
}
-keepattributes Signature,InnerClasses,EnclosingMethod
