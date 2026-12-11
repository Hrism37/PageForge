-keep class com.tom_roush.pdfbox.** { *; }
-keep class org.bouncycastle.** { *; }
-keep class com.pageforge.pdf.core.** { *; }

# Optional codecs and desktop-only APIs that PDFBox references but that are
# absent on Android. R8 fails the release build if these stay unresolved.
-dontwarn org.bouncycastle.**
-dontwarn javax.naming.**
-dontwarn java.awt.**
-dontwarn javax.imageio.**
-dontwarn com.gemalto.jp2.**
-dontwarn com.google.zxing.**
-dontwarn org.apache.pdfbox.**
-dontwarn com.tom_roush.harmony.**

# PDFBox resolves security handlers reflectively through this registry.
-keep class * extends com.tom_roush.pdfbox.pdmodel.encryption.SecurityHandler
-keep class com.tom_roush.pdfbox.pdmodel.encryption.StandardSecurityHandler { *; }
