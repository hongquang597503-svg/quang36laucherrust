-keep class dev.quang36.laucherrust.bridge.** { *; }
-keep class net.kdt.pojavlaunch.** { *; }
-keep class com.oracle.dalvik.** { *; }
-keep class org.lwjgl.** { *; }
-keepclasseswithmembers class * {
    native <methods>;
}
-keepattributes Signature,InnerClasses,EnclosingMethod
