# File Manager Pro R8 / ProGuard Configuration (v0.3.88)
# Allows R8 code shrinking across app classes while keeping reflection/JNI/UI entry points.
-keepattributes SourceFile,LineNumberTable
-keepattributes *Annotation*

-keep class com.aishhatorah.filemanagerpro.BuildConfig { *; }
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep public class * extends android.view.View {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
    public void set*(...);
}

-dontwarn java.lang.invoke.**
-dontwarn javax.annotation.**
-dontwarn org.xmlpull.v1.**
-dontwarn org.slf4j.**
-dontwarn org.apache.commons.**

-keep class net.sf.sevenzipjbinding.** { *; }
-keep class com.github.junrar.** { *; }
-keep class org.videolan.** { *; }
-dontwarn org.videolan.**
