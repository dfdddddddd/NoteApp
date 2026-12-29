# Unused code is left out of a release; nothing is renamed. A report of a crash can be read as it is, and
# names that end up in files or are looked up while running stay what they were.
-dontobfuscate
-keepattributes SourceFile,LineNumberTable

# PDFBox can read JPEG 2000 pictures with a library of its own, which this app has never had.
-dontwarn com.gemalto.jp2.**

# Ktor asks whether a debugger is there by a part of Java that Android has not, and takes its absence for a no.
-dontwarn java.lang.management.ManagementFactory
-dontwarn java.lang.management.RuntimeMXBean
