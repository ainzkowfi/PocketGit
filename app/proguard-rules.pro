# Keep Eclipse JGit classes and resource bundles intact for reflection/i18n
-keep class org.eclipse.jgit.** { *; }
-keep interface org.eclipse.jgit.** { *; }
-dontwarn org.eclipse.jgit.**
-dontwarn javax.lang.model.**
-dontwarn java.lang.management.**
-dontwarn org.ietf.jgss.**
-keep class org.slf4j.** { *; }
-dontwarn org.slf4j.**
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
