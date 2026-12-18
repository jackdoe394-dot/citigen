-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Optional desktop classes referenced by transitive jars (e.g. Log4j/Tika)
-dontwarn org.osgi.**
-dontwarn org.apache.logging.log4j.**

# Temporary unblock for optional desktop classes in transitive jars
-ignorewarnings
