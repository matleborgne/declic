# Le service Shizuku est instancié par son nom dans un autre processus.
-keep class app.declic.sys.ShellService { *; }
-keep class rikka.shizuku.ShizukuProvider { *; }
-keepnames class moe.shizuku.api.BinderContainer
-keepclassmembers class moe.shizuku.api.BinderContainer { public static final android.os.Parcelable$Creator CREATOR; }
-keep class * extends com.google.zxing.Reader { *; }
-dontwarn **
-keepattributes SourceFile,LineNumberTable
-dontobfuscate
