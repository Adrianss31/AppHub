-keepattributes *Annotation*, InnerClasses
-keep,includedescriptorclasses class io.github.adrianss31.apphub.**$$serializer { *; }
-keepclassmembers class io.github.adrianss31.apphub.** {
    *** Companion;
}
-keepclasseswithmembers class io.github.adrianss31.apphub.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep class io.github.adrianss31.apphub.backup.AutoBackupWorker { public <init>(...); }
