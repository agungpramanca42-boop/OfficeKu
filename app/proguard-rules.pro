# JNI entry points are looked up by name.
-keep class dev.offlineoffice.pdf.PdfiumNative { native <methods>; }

# PdfBox-Android optional JP2 encoder is not bundled.
-dontwarn com.gemalto.jp2.**
-keep class com.tom_roush.pdfbox.** { *; }
-keep class org.apache.fontbox.** { *; }
